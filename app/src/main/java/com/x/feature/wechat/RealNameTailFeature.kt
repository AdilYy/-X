package com.x.feature.wechat

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import com.x.host.SelfAccount
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method

private const val TAG = "X/RealNameBadge"
private const val RETRY_MS = 60_000L

/** 实名缓存所在的数据分区。 */
internal const val REAL_NAME_NAMESPACE = "x_real_name_tail"

/**
 * 群聊实名：群聊成员昵称后追加支付打码实名，查不到时显示昵称尾字。
 *
 * 只在群聊消息上生效；昵称还原仅限本模块写入的完整文本。
 */
class RealNameTailFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("real_name_tail")!!

    private data class Decoration(val base: String, val rendered: String)
    private class Binding(val base: String)

    private val main = Handler(Looper.getMainLooper())
    private val originals = java.util.concurrent.ConcurrentHashMap<TextView, Decoration>()
    private val bindings = java.util.concurrent.ConcurrentHashMap<View, Binding>()
    private val names = HashMap<String, String>()
    private val retryAt = HashMap<String, Long>()
    private val tailCache = HashMap<String, String?>()
    private val decorated = HashMap<String, String>()

    private var config: ConfigSource? = null
    private var diagnostics: SharedPreferences? = null
    private var cache: SharedPreferences? = null
    private var account = ""
    private var query: RealNameQuery? = null
    private var displayName: Method? = null
    private var binding: ChatBinding? = null

    /** 安装群聊绑定钩子。 */
    override fun install(context: FeatureContext) {
        config = context.config
        diagnostics = context.diagnostics
        account = SelfAccount.wxid(context.appContext)
        cache = if (account.isBlank()) null else runCatching {
            AccountData.preferences(requireNotNull(context.appContext), REAL_NAME_NAMESPACE, account)
        }.getOrNull()
        loadNames()
        if (!context.isMainProcess) return
        val bind = requireNotNull(context.target("chat_bind")) { "聊天绑定目标未解析" }
        val chat = ChatBinding().apply { resolveMessageClass(context) }
        binding = chat
        displayName = context.target("display_name")
        val queueReady = WeChatNetQueue.install(context)
        val realName = RealNameQuery(context, TAG)
        val responseReady = realName.install()
        if (queueReady && responseReady) {
            query = realName
        } else {
            XDiagnostics.recordFeatureIssue(
                    diagnostics, spec.id,
                    "实名查询通道未就绪，群聊昵称只显示尾字", required = false
            )
        }
        val handle = context.hooks.hook(
                bind,
                XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    if (enabled(config)) {
                        try {
                            decorate(chain.getThisObject(), chain.getArgs(), context)
                        } catch (t: Throwable) {
                            XLog.w(TAG, "群聊实名装饰失败：${XLog.errorType(t)}")
                        }
                    }
                    result
                },
                "x.real_name.badge.bind"
        )
        if (handle == null) {
            XLog.w(TAG, "群聊绑定 Hook 安装失败")
            return
        }
        XLog.i(TAG, "群聊实名已接管：队列就绪=$queueReady 查询就绪=$responseReady")
    }

    /** 开关关闭时还原已写入的昵称。 */
    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (featureId != spec.id || enabled) return
        val cleanup = Runnable(::restoreAll)
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else main.post(cleanup)
    }

    private fun restoreAll() {
        for ((view, value) in originals.entries.toList()) {
            if (view.text.toString() == value.rendered) view.text = value.base
        }
        originals.clear()
        bindings.clear()
        synchronized(retryAt) { retryAt.clear() }
    }

    /** 一次条目绑定：读取消息、定位群聊昵称并追加实名。 */
    private fun decorate(adapter: Any?, args: List<Any?>, context: FeatureContext) {
        if (!ensureAccount(context)) return
        val chat = binding ?: return
        val holder = args.getOrNull(0) ?: return
        val position = Reflect.intOf(args.getOrNull(1)) ?: return
        val itemView = Reflect.read(holder, Reflect.field(holder.javaClass, "itemView")) as? View ?: return
        bindings.remove(itemView)
        restore(itemView)
        val message = chat.messageAt(adapter, position) ?: return
        val info = chat.read(message) ?: return
        val talker = info.talker.orEmpty()
        if (info.isSend != 0 || !talker.endsWith("@chatroom")) return
        val username = senderOf(info.content, info.isSend) ?: return
        if (username.endsWith("@chatroom")) return
        val base = WeChatNames.display(displayName, username, talker) { username }
        if (base.isEmpty()) return
        val state = Binding(base)
        bindings[itemView] = state
        val masked = names[username]
        if (masked != null) {
            applyBadge(itemView, base, "「$masked」")
            return
        }
        val tail = tailOf(base)
        if (tail != null) applyBadge(itemView, base, "「$tail」")
        if (tail != null) decorated[username] = tail
        requestQuery(username, talker, itemView, state)
    }

    /** 为未知成员发起实名查询，结果回来后再写回对应条目。 */
    private fun requestQuery(username: String, room: String, itemView: View, state: Binding) {
        val runtime = query ?: return
        val requestAccount = account
        val now = SystemClock.elapsedRealtime()
        synchronized(retryAt) {
            if ((retryAt[username] ?: 0L) > now) return
            retryAt[username] = now + RETRY_MS
        }
        val reference = WeakReference(itemView)
        val started = runtime.query(username, room) { raw ->
            val masked = RealNameTailLogic.display(raw)
            if (masked.isEmpty()) return@query
            main.post {
                if (account != requestAccount || !enabled(config)) return@post
                names[username] = masked
                save(username, masked)
                val view = reference.get() ?: return@post
                if (bindings[view] !== state || !view.isAttachedToWindow) return@post
                applyBadge(view, state.base, "「$masked」")
            }
        }
        if (!started) {
            synchronized(retryAt) { retryAt.remove(username) }
            XLog.w(TAG, "实名查询提交失败")
        }
    }

    /** 在条目视图里找唯一的昵称文本并追加实名；匹配不唯一时不动。 */
    private fun applyBadge(root: View, base: String, badge: String): Boolean {
        val matches = ArrayList<TextView>()
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            if (view is TextView) {
                val current = view.text?.toString().orEmpty()
                val known = originals[view]
                if (current == base || (known != null && known.base == base && current == known.rendered)) {
                    matches.add(view)
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) stack.addLast(view.getChildAt(index))
            }
        }
        val view = matches.singleOrNull() ?: return false
        val target = base + badge
        originals[view] = Decoration(base, target)
        if (view.text.toString() != target) view.text = target
        return true
    }

    /** 还原本模块写入的昵称文本。 */
    private fun restore(root: View) {
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            if (view is TextView) {
                originals.remove(view)?.let { value ->
                    if (view.text.toString() == value.rendered) view.text = value.base
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) stack.addLast(view.getChildAt(index))
            }
        }
    }

    /** 群聊正文前的发送者 wxid。 */
    private fun senderOf(content: String?, isSend: Int): String? {
        val prefix = MessageXml.groupPrefix(content, isSend) ?: return null
        val name = prefix.trim().trimEnd(':', '：').trim()
        return name.ifEmpty { null }
    }

    /** 昵称尾字：取最后一个码点，emoji 不拆半。 */
    private fun tailOf(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val end = trimmed.length
        val start = if (Character.isLowSurrogate(trimmed[end - 1]) && end >= 2 &&
                Character.isHighSurrogate(trimmed[end - 2])
        ) end - 2 else end - 1
        return trimmed.substring(start, end)
    }

    /** 读取历史缓存里满足展示规则的打码实名。 */
    private fun loadNames() {
        val prefs = cache ?: return
        try {
            for ((key, value) in prefs.all) {
                if (key is String && value is String) {
                    val masked = RealNameTailLogic.acceptable(value)
                    if (masked.isNotEmpty()) names[key] = masked
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun ensureAccount(context: FeatureContext): Boolean {
        val current = SelfAccount.wxid(context.appContext)
        if (current != account) {
            restoreAll()
            account = current
            names.clear()
            decorated.clear()
            synchronized(retryAt) { retryAt.clear() }
            cache = if (current.isBlank()) null else runCatching {
                AccountData.preferences(requireNotNull(context.appContext), REAL_NAME_NAMESPACE, current)
            }.getOrNull()
            loadNames()
        }
        return current.isNotBlank()
    }

    private fun save(username: String, masked: String) {
        try {
            cache?.edit()?.putString(username, masked)?.apply()
        } catch (_: Throwable) {
        }
    }

    private fun enabled(current: ConfigSource?): Boolean =
            current != null && FeatureSwitch.on(
                    current, XConfig.KEY_REAL_NAME_TAIL, XConfig.DEFAULT_REAL_NAME_TAIL
            )
}
