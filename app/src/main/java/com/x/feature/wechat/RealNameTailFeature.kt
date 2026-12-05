package com.x.feature.wechat

import android.app.Activity
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import com.x.host.XActivity
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "X/RealNameTail"
/** 实名缓存所在的数据分区。 */
internal const val REAL_NAME_NAMESPACE = "x_real_name_tail"
private const val CONTACT_ANCHOR_TITLE = "朋友资料"
private const val CONTACT_MOMENTS_TITLE = "朋友圈"

/** 一次查询最多等这么久，超时按失败提示。 */
private const val QUERY_TIMEOUT_MS = 15_000L

/** 实名校验：资料页 ID 下方显示脱敏实名，点击重新查询。 */
class RealNameTailFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("real_name_tail")!!

    private var config: ConfigSource? = null
    private var diagnostics: SharedPreferences? = null
    private var cache: SharedPreferences? = null
    private var query: RealNameQuery? = null
    private val main = Handler(Looper.getMainLooper())

    /** 安装资料页钩子与实名查询通道。 */
    override fun install(context: FeatureContext) {
        config = context.config
        diagnostics = context.diagnostics
        cache = context.dataPreferences(REAL_NAME_NAMESPACE)
        if (!context.isMainProcess) return
        val initView = requireNotNull(context.target("profile_contact_init")) {
            "联系人资料页初始化目标未解析"
        }
        val click = requireNotNull(context.target("profile_contact_click")) {
            "联系人资料页点击目标未解析"
        }
        val preferenceClass = click.parameterTypes.getOrNull(1)
                ?: throw IllegalStateException("资料页点击目标缺少 Preference 参数")
        val queueReady = WeChatNetQueue.install(context)
        val realName = RealNameQuery(context, TAG)
        val responseReady = realName.install()
        if (queueReady && responseReady) {
            query = realName
        } else {
            val reason = when {
                !queueReady && !responseReady -> "实名查询发送和响应通道都未解析"
                !queueReady -> "实名查询发送通道未解析"
                else -> "实名查询响应通道未解析"
            }
            XDiagnostics.recordFeatureIssue(
                    diagnostics, spec.id,
                    "$reason，资料页仍可显示缓存，点击查询会失败",
                    required = false
            )
        }
        context.hooks.hook(
                initView,
                XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    if (enabled()) {
                        try {
                            (chain.getThisObject() as? Activity)?.let { inject(it, preferenceClass) }
                        } catch (t: Throwable) {
                            XLog.w(TAG, "实名校验入口插入失败：${t.message}")
                        }
                    }
                    result
                },
                "x.real_name_tail.init"
        )
        context.hooks.hook(
                click,
                XposedInterface.Hooker { chain ->
                    val args = chain.getArgs()
                    if (args.size > 1 &&
                            ProfileRows.REAL_NAME_TAIL_KEY == ProfileRows.keyOf(args[1])) {
                        refresh(chain.getThisObject() as? Activity)
                        true
                    } else {
                        chain.proceed()
                    }
                },
                "x.real_name_tail.click"
        )
        XLog.i(TAG, "实名校验已接管，队列就绪：${WeChatNetQueue.ready()}")
    }

    private fun enabled(): Boolean {
        val current = config ?: return false
        return FeatureSwitch.on(current, XConfig.KEY_REAL_NAME_TAIL, XConfig.DEFAULT_REAL_NAME_TAIL)
    }

    private fun inject(activity: Activity, preferenceClass: Class<*>) {
        if (wxid(activity).isEmpty()) return
        ProfileRows.postInsert(activity) { addRow(activity, preferenceClass) }
    }

    private fun addRow(activity: Activity, preferenceClass: Class<*>) {
        val wxid = wxid(activity)
        if (wxid.isEmpty()) return
        val screen = ProfileRows.screen(activity)
        if (screen == null) {
            ProfileRows.reportIssue(null, diagnostics, spec.id, "取页面")
            return
        }
        val title = titleOf(wxid)
        val existing = ProfileRows.find(screen, ProfileRows.REAL_NAME_TAIL_KEY)
        if (existing != null) {
            ProfileRows.clearIssue(diagnostics, spec.id)
            ProfileRows.order(screen)
            applyTitle(activity, title)
            return
        }
        val row = ProfileRows.newRow(
                activity, preferenceClass, ProfileRows.REAL_NAME_TAIL_KEY, title
        )
        if (row == null) {
            ProfileRows.reportIssue(screen, diagnostics, spec.id, "造行")
            return
        }
        val inserted = ProfileRows.insertAfter(
                screen,
                row,
                listOf(ProfileRows.GROUP_HISTORY_KEY, ProfileRows.PROFILE_ID_KEY),
                listOf(CONTACT_ANCHOR_TITLE, CONTACT_MOMENTS_TITLE)
        )
        if (!inserted) {
            ProfileRows.reportIssue(screen, diagnostics, spec.id, "插入")
            return
        }
        ProfileRows.clearIssue(diagnostics, spec.id)
        XLog.i(TAG, "已插入实名校验行，长度=${title.length}")
        ProfileRows.bind(activity, title) { refresh(activity) }
    }

    /** 点击行：每次都真发一次查询，成功或失败都会给出提示。 */
    private fun refresh(activity: Activity?) {
        val page = activity ?: return
        val wxid = wxid(page)
        if (wxid.isEmpty()) {
            UiSupport.toast(page, RealNameTailLogic.notice("取不到成员 ID"))
            return
        }
        val realName = query
        if (realName == null) {
            applyTitle(page, RealNameTailLogic.title(RealNameTailLogic.State.Failed))
            UiSupport.toast(page, RealNameTailLogic.notice("当前版本不支持查询"))
            return
        }
        applyTitle(page, RealNameTailLogic.title(RealNameTailLogic.State.Querying))
        val finished = AtomicBoolean(false)

        fun finish(name: String?, failure: String?) {
            if (!finished.compareAndSet(false, true)) return
            main.post {
                // 查询期间用户可能已经离开资料页，能对上同一个成员才写回行标题。
                val target = livePage(wxid) ?: page
                val shown = RealNameTailLogic.display(name)
                if (shown.isNotEmpty()) {
                    save(wxid, shown)
                    render(target, shown)
                    UiSupport.toast(target, RealNameTailLogic.notice(shown))
                } else if (failure != null) {
                    // 通道或超时：手里还有可用结果就继续显示，没有才明确报失败。
                    val known = cachedName(wxid)
                    applyTitle(target, if (known.isEmpty()) {
                        RealNameTailLogic.title(RealNameTailLogic.State.Failed)
                    } else {
                        RealNameTailLogic.title(RealNameTailLogic.State.Found(RealNameTailLogic.display(known)))
                    })
                    UiSupport.toast(target, RealNameTailLogic.notice(failure))
                    XLog.w(TAG, "实名查询失败：$wxid")
                } else {
                    // 查询走完但没有姓名：对方很可能未实名，顺手清掉可能被污染的旧缓存。
                    forget(wxid)
                    applyTitle(target, RealNameTailLogic.title(RealNameTailLogic.State.NotFound))
                    UiSupport.toast(target, RealNameTailLogic.notice("未查到，对方可能未实名"))
                    XLog.w(TAG, "实名查询未取到姓名：$wxid")
                }
            }
        }

        val room = ProfilePageLogic.room(ProfilePageLogic.of(page.intent))
        val started = realName.query(wxid, room) { name -> finish(name, null) }
        if (!started) {
            finish(null, "查询通道未就绪，稍后再试")
            return
        }
        main.postDelayed({ finish(null, "查询超时，稍后再试") }, QUERY_TIMEOUT_MS)
    }

    private fun render(activity: Activity, value: String) {
        val title = RealNameTailLogic.title(value)
        applyTitle(activity, title)
        XLog.i(TAG, "实名校验已更新，长度=${title.length}")
        XDiagnostics.hit(diagnostics, spec.id)
    }

    /** 改行标题并同步已渲染的文本，再绑一次点击。 */
    private fun applyTitle(activity: Activity, title: String) {
        val screen = ProfileRows.screen(activity) ?: return
        val row = ProfileRows.find(screen, ProfileRows.REAL_NAME_TAIL_KEY) ?: return
        val previous = ProfileRows.titleOf(row)
        ProfileRows.updateTitle(activity, row, previous, title)
        if (!activity.isFinishing && !activity.isDestroyed) {
            ProfileRows.bind(activity, title) { refresh(activity) }
        }
    }

    /** 当前前台页面如果还是这个成员，就用它写回，避免写到已经销毁的旧列表上。 */
    private fun livePage(wxid: String): Activity? {
        val current = XActivity.current() ?: return null
        if (current.isFinishing || current.isDestroyed) return null
        return if (wxid(current) == wxid) current else null
    }

    private fun wxid(activity: Activity): String =
            ProfilePageLogic.member(ProfilePageLogic.of(activity.intent))

    private fun titleOf(wxid: String): String {
        val known = cachedName(wxid)
        return if (known.isEmpty()) {
            RealNameTailLogic.title(RealNameTailLogic.State.Pending)
        } else {
            RealNameTailLogic.title(RealNameTailLogic.State.Found(RealNameTailLogic.display(known)))
        }
    }

    /** 读缓存；不合格的值（例如历史误存的英文状态词）直接清掉，避免继续显示 `r`。 */
    private fun cachedName(wxid: String): String {
        val raw = try {
            cache?.getString(wxid, null)
        } catch (_: Throwable) {
            null
        }
        val accepted = RealNameTailLogic.acceptable(raw)
        if (raw != null && accepted.isEmpty()) forget(wxid)
        return accepted
    }

    private fun save(wxid: String, name: String) {
        try {
            cache?.edit()?.putString(wxid, name)?.apply()
        } catch (_: Throwable) {
        }
    }

    private fun forget(wxid: String) {
        try {
            cache?.edit()?.remove(wxid)?.apply()
        } catch (_: Throwable) {
        }
    }
}
