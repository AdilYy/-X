package com.x.feature.wechat

import android.app.Activity
import android.content.Intent
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import io.github.libxposed.api.XposedInterface

private const val TAG = "X/ProfileId"
private const val TITLE_PREFIX = "ID："
private const val CONTACT_ANCHOR_TITLE = "朋友资料"
private const val CONTACT_MOMENTS_TITLE = "朋友圈"
private const val ROOM_ANCHOR_KEY = "room_name"
private const val COPY_DEBOUNCE_MS = 500L

/** 显示原始 ID：资料页插入一行原始 ID，点击复制。 */
class ProfileIdFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("profile_id")!!

    private var config: ConfigSource? = null
    private var diagnostics: android.content.SharedPreferences? = null

    @Volatile
    private var lastCopyAt = 0L

    /** 安装资料页钩子。 */
    override fun install(context: FeatureContext) {
        config = context.config
        diagnostics = context.diagnostics
        hookPage(context, false)
        hookPage(context, true)
        XLog.i(TAG, "资料页原始 ID 已接管")
    }

    private fun hookPage(context: FeatureContext, chatroom: Boolean) {
        val initId = if (chatroom) "profile_chatroom_init" else "profile_contact_init"
        val clickId = if (chatroom) "profile_chatroom_click" else "profile_contact_click"
        val initView = requireNotNull(
                if (chatroom) context.target("profile_chatroom_init")
                else context.target("profile_contact_init")
        ) { "资料页初始化目标未解析：$initId" }
        val click = requireNotNull(
                if (chatroom) context.target("profile_chatroom_click")
                else context.target("profile_contact_click")
        ) { "资料页点击目标未解析：$clickId" }
        val preferenceClass = click.parameterTypes.getOrNull(1)
                ?: throw IllegalStateException("资料页点击目标缺少 Preference 参数：$clickId")
        val suffix = if (chatroom) "chatroom" else "contact"
        val id = spec.id
        context.hooks.hook(
                initView,
                XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    try {
                        val current = config
                        if (current != null && FeatureSwitch.on(
                                        current,
                                        XConfig.KEY_PROFILE_ID,
                                        XConfig.DEFAULT_PROFILE_ID
                                )) {
                            val activity = chain.getThisObject() as? Activity
                            if (activity != null) inject(activity, chatroom, preferenceClass)
                        }
                    } catch (t: Throwable) {
                        XLog.w(TAG, "资料页 ID 入口插入失败：${t.message}")
                    }
                    result
                },
                "x.profile_id.$suffix.init"
        )
        context.hooks.hook(
                click,
                XposedInterface.Hooker { chain ->
                    val args = chain.getArgs()
                    val title = if (args.size > 1 && ProfileRows.PROFILE_ID_KEY == ProfileRows.keyOf(args[1])) {
                        ProfileRows.titleOf(args[1])
                    } else {
                        ""
                    }
                    if (title.startsWith(TITLE_PREFIX)) {
                        val activity = chain.getThisObject() as? Activity
                        copy(activity, title.substring(TITLE_PREFIX.length), id)
                        true
                    } else {
                        chain.proceed()
                    }
                },
                "x.profile_id.$suffix.click"
        )
    }

    private fun inject(activity: Activity, chatroom: Boolean, preferenceClass: Class<*>) {
        val id = ProfileIdLogic.username(activity.intent, chatroom)
        if (id.isEmpty()) {
            XLog.w(TAG, "资料页取不到 ID，跳过插入")
            return
        }
        val title = TITLE_PREFIX + id
        ProfileRows.postInsert(activity) { addRow(activity, id, title, chatroom, preferenceClass) }
    }

    private fun addRow(
            activity: Activity,
            id: String,
            title: String,
            chatroom: Boolean,
            preferenceClass: Class<*>
    ) {
        val screen = ProfileRows.screen(activity)
        if (screen == null) {
            ProfileRows.reportIssue(null, diagnostics, spec.id, "取页面")
            return
        }
        if (ProfileRows.find(screen, ProfileRows.PROFILE_ID_KEY) != null) {
            ProfileRows.clearIssue(diagnostics, spec.id)
            ProfileRows.order(screen)
            ProfileRows.bind(activity, title) { copy(activity, id, spec.id) }
            return
        }
        val row = ProfileRows.newRow(
                activity, preferenceClass, ProfileRows.PROFILE_ID_KEY, title, ""
        )
        if (row == null) {
            ProfileRows.reportIssue(screen, diagnostics, spec.id, "造行")
            return
        }
        val inserted = ProfileRows.insertAfter(
                screen,
                row,
                if (chatroom) listOf(ROOM_ANCHOR_KEY) else emptyList(),
                if (chatroom) emptyList() else listOf(CONTACT_ANCHOR_TITLE, CONTACT_MOMENTS_TITLE)
        )
        if (!inserted) {
            ProfileRows.reportIssue(screen, diagnostics, spec.id, "插入")
            return
        }
        ProfileRows.clearIssue(diagnostics, spec.id)
        ProfileRows.order(screen)
        XLog.i(TAG, "已插入 ID 行：$title")
        ProfileRows.bind(activity, title) { copy(activity, id, spec.id) }
    }

    private fun copy(activity: Activity?, id: String, diagId: String) {
        val now = System.currentTimeMillis()
        if (now - lastCopyAt < COPY_DEBOUNCE_MS) return
        lastCopyAt = now
        if (activity == null || id.isEmpty()) return
        if (!UiSupport.copy(activity, "ID", id)) return
        UiSupport.toast(activity, "已复制：$id")
        XDiagnostics.hit(diagnostics, diagId)
        XLog.i(TAG, "已复制 ID: $id")
    }
}

/** 原始 ID 读取。 */
object ProfileIdLogic {

    /** 从资料页 Intent 取原始 ID。 */
    fun username(intent: Intent?): String = username(intent, false)

    /** 按页面类型从资料页 Intent 取原始 ID。 */
    fun username(intent: Intent?, chatroom: Boolean): String {
        if (intent == null) return ""
        if (chatroom) {
            val room = stringExtra(intent, "RoomInfo_Id")
            if (room.isNotEmpty()) return room
            return ProfilePageLogic.room(ProfilePageLogic.of(intent))
        }
        val contact = stringExtra(intent, "Contact_User")
        if (contact.isNotEmpty()) return contact
        val alias = stringExtra(intent, "Contact_Username")
        if (alias.isNotEmpty()) return alias
        val userName = stringExtra(intent, "user_name")
        if (userName.isNotEmpty()) return userName
        return stringExtra(intent, "UserName")
    }

    /** 原始 ID 展示文案。 */
    fun display(raw: String): String = "微信号/原始ID：$raw"

    /** 资料页偏好行标题。 */
    fun title(raw: String): String = "ID：$raw"

    private fun stringExtra(intent: Intent?, key: String): String = try {
        intent?.getStringExtra(key).orEmpty()
    } catch (_: Throwable) {
        ""
    }
}
