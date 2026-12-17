package com.x.feature.wechat

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import com.x.host.SelfAccount
import io.github.libxposed.api.XposedInterface
import java.util.WeakHashMap

private const val TAG = "X/MemberTitle"
private const val MEMBER_DEFAULT_TITLE = "群员"

/** 群员头衔：在群聊昵称旁追加自定义头衔或默认群员头衔。 */
class MemberTitleFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("member_title")!!

    private var config: ConfigSource? = null
    private var store: MemberTitleStore? = null
    private var account = ""
    private val binding = ChatBinding()
    private val decorations = WeakHashMap<TextView, Decoration>()

    /** 安装聊天绑定钩子。 */
    override fun install(context: FeatureContext) {
        config = context.config
        account = SelfAccount.wxid(context.appContext)
        store = storeFor(context, account)
        if (store == null) {
            XDiagnostics.recordFeatureIssue(context.diagnostics, spec.id, "等待微信账号就绪", required = false)
        }
        binding.resolveMessageClass(context)
        ChatMenuHost.register(context, ChatMenuAction(
                id = MENU_ITEM_ID,
                title = MENU_TITLE,
                key = XConfig.KEY_MEMBER_TITLE,
                diagId = spec.id,
                moveToFront = true,
                accepts = { info -> info?.talker?.endsWith("@chatroom") == true &&
                        info.isSend == 0 && !MessageXml.groupPrefix(info.content, info.isSend).isNullOrBlank() },
                run = { view, _, info -> editTitle(context, view, info?.talker.orEmpty(),
                        MessageXml.groupPrefix(info?.content, info?.isSend ?: 0).orEmpty().substringBefore(':').trim()) }
        ))
        ChatMenuHost.install(context)
        val bind = requireNotNull(context.target("chat_bind")) { "聊天绑定目标未解析" }
        val handle = context.hooks.hook(
                bind,
                XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    try {
                        val args = chain.getArgs()
                        val holder = args.getOrNull(0)
                        val itemView = binding.itemView(holder)
                        restoreRow(itemView)
                        if (enabled(config)) decorate(chain.getThisObject(), args, context)
                    } catch (t: Throwable) {
                        XLog.w(TAG, "群员头衔装饰失败：${XLog.errorType(t)}")
                    }
                    result
                },
                "x.member_title.bind"
        )
        if (handle == null) {
            XLog.w(TAG, "聊天绑定 Hook 安装失败")
            return
        }
        XLog.i(TAG, "群员头衔已接管")
    }

    /** 关闭时还原已写入的昵称。 */
    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (featureId != spec.id || enabled) return
        restoreAll()
    }

    override fun onAppearanceChanged(featureId: String) {
        if (featureId == spec.id) restoreAll()
    }

    private fun decorate(adapter: Any?, args: List<Any?>, context: FeatureContext) {
        if (!ensureAccount(context)) return
        val holder = args.getOrNull(0) ?: return
        val position = com.x.core.Reflect.intOf(args.getOrNull(1)) ?: return
        val itemView = binding.itemView(holder) ?: return
        val message = binding.messageAt(adapter, position) ?: return
        val info = binding.read(message) ?: return
        val talker = info.talker.orEmpty()
        if (info.isSend != 0 || !talker.endsWith("@chatroom")) return
        val sender = senderOf(info.content, info.isSend) ?: return
        val base = WeChatNames.display(context.target("display_name"), sender, talker) { sender }
        if (base.isEmpty()) return
        val custom = store?.customTitle(talker, sender).orEmpty()
        val title = custom.ifEmpty {
            if (FeatureSwitch.on(config ?: return, XConfig.KEY_MEMBER_TITLE_SHOW_MEMBER,
                            XConfig.DEFAULT_MEMBER_TITLE_SHOW_MEMBER)) MEMBER_DEFAULT_TITLE else ""
        }
        if (title.isEmpty()) return
        val view = findNickname(itemView, base) ?: return
        val original = view.text
        val target = original.toString() + "【" + title + "】"
        val color = store?.customColorSpec(talker, sender)?.color
            ?: (runCatching { android.graphics.Color.parseColor(MemberTitleStore.DEFAULT_MEMBER_COLOR) }.getOrDefault(0))
        decorations[view] = Decoration(original, target)
        if (view.text.toString() != target) {
            view.text = SpannableStringBuilder(target).apply {
                setSpan(ForegroundColorSpan(color), target.length - title.length - 1, target.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun senderOf(content: String?, isSend: Int): String? {
        val prefix = MessageXml.groupPrefix(content, isSend) ?: return null
        return prefix.trim().trimEnd(':', '：').trim().ifEmpty { null }
    }

    private fun findNickname(root: View, base: String): TextView? {
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            if (view is TextView) {
                val text = view.text?.toString().orEmpty()
                if (text == base || text.startsWith(base + "「") && text.endsWith("」")) return view
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) stack.addLast(view.getChildAt(index))
            }
        }
        return null
    }

    private fun enabled(current: ConfigSource?): Boolean =
            current != null && FeatureSwitch.on(current, XConfig.KEY_MEMBER_TITLE, XConfig.DEFAULT_MEMBER_TITLE)

    private fun storeFor(context: FeatureContext, owner: String): MemberTitleStore? {
        if (owner.isBlank()) return null
        val app = context.appContext ?: return null
        return runCatching { MemberTitleStore(AccountData.preferences(app, NAMESPACE, owner)) }.getOrNull()
    }

    private fun ensureAccount(context: FeatureContext): Boolean {
        val current = SelfAccount.wxid(context.appContext)
        if (current != account) {
            restoreAll()
            account = current
            store = storeFor(context, current)
        }
        return current.isNotBlank() && store != null
    }

    private fun restoreRow(root: View?) {
        if (root == null) return
        val stack = ArrayDeque<View>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeLast()
            if (view is TextView) restore(view)
            if (view is ViewGroup) for (index in 0 until view.childCount) stack.addLast(view.getChildAt(index))
        }
    }

    private fun restoreAll() {
        decorations.keys.toList().forEach(::restore)
    }

    private fun restore(view: TextView) {
        val saved = decorations.remove(view) ?: return
        if (view.text?.toString() == saved.rendered) view.text = saved.original
    }

    private fun editTitle(context: FeatureContext, view: View?, roomId: String, wxid: String): Boolean {
        if (!ensureAccount(context)) return false
        val activity = UiSupport.activityOf(view) ?: return false
        if (activity.isFinishing || activity.isDestroyed || roomId.isBlank() || wxid.isBlank()) return false
        val currentStore = store ?: return false
        val targetAccount = account
        val input = EditText(activity).apply {
            hint = "最多 8 个字；留空移除自定义头衔"
            setText(currentStore.customTitle(roomId, wxid))
        }
        AlertDialog.Builder(activity).setTitle("设置群员头衔").setView(input)
                .setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
                    if (SelfAccount.wxid(context.appContext) != targetAccount) {
                        Toast.makeText(activity, "账号已切换，请重新打开编辑", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val title = MemberTitleStore.cleanTitle(input.text.toString())
                    val color = currentStore.customColorSpec(roomId, wxid)?.let { "#%08X".format(it.color) }.orEmpty()
                    currentStore.saveCustom(roomId, wxid, title, color)
                    restoreAll()
                    Toast.makeText(activity, if (title.isEmpty()) "自定义头衔已移除" else "群员头衔已保存", Toast.LENGTH_SHORT).show()
                }.show()
        return true
    }

    private companion object {
        const val NAMESPACE = "x_member_title"
        const val MENU_ITEM_ID = 0x4D544954
        const val MENU_TITLE = "设置群员头衔"
    }

    private data class Decoration(val original: CharSequence, val rendered: String)
}
