package com.x.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.x.config.XSettings
import com.x.core.XToast
import com.x.feature.wechat.HostConversation
import com.x.feature.wechat.HostWriteRuntime
import com.x.feature.wechat.GroupActivityPolicy
import com.x.feature.wechat.GroupNotice
import com.x.feature.wechat.TextMessageSender
import com.x.host.SelfAccount
import com.x.ui.components.*
import top.yukonga.miuix.kmp.basic.ScrollBehavior

@Composable
internal fun GroupActivityScreen(
        chat: ChatUi, feature: FeatureUi, onToggle: (String, Boolean) -> Unit,
        onText: (String, String) -> Unit, scroll: ScrollBehavior, top: Dp, bottom: Dp, onBack: () -> Unit
) {
    val context = LocalContext.current
    val owner = SelfAccount.wxid(context)
    var enabled by remember(owner) { mutableStateOf(feature.enabled) }
    var policy by remember(owner, chat.groupActivity) {
        mutableStateOf(runCatching { GroupActivityPolicy.read(chat.groupActivity, owner) }
                .getOrDefault(GroupActivityPolicy()))
    }
    var groups by remember(owner) { mutableStateOf<List<HostConversation>?>(null) }
    val dialogs = remember(owner) { XUiDialogs() }
    val operation = remember(owner) { UiOperation() }
    DisposableEffect(operation) { onDispose { operation.cancel() } }
    val controls = feature.switchEnabled && enabled
    fun choose(send: Boolean) {
        val selected = if (send) policy.send else policy.local
        fun open(items: List<HostConversation>) {
            dialogs.chooseContacts(if (send) "本人发送的群聊" else "本机提示的群聊", items, selected) {
                policy = if (send) policy.copy(send = it) else policy.copy(local = it)
            }
        }
        groups?.let { open(it); return }
        if (HostWriteRuntime.current() == null) {
            XToast.show(context, "通讯录服务暂不可用")
            if (selected.isNotEmpty()) open(emptyList())
            return
        }
        operation.run("正在读取群聊", block = {
            requireNotNull(HostWriteRuntime.current()).conversations(owner, groupsOnly = true)
        }) { result ->
            if (SelfAccount.wxid(context) != owner) return@run
            result.onSuccess { rooms ->
                groups = rooms
                open(rooms)
            }.onFailure {
                XToast.show(context, "群聊读取失败，请重试")
                if (selected.isNotEmpty()) open(emptyList())
            }
        }
    }
    fun summary(rooms: Set<String>) = if (rooms.isEmpty()) "未选择，不生效" else "已选 ${rooms.size} 个群聊"
    XPage(scroll, topInset = top, contentBottomPadding = bottom, bottomBar = {
        XBottomBar("保存设置", enabled = !operation.busy) {
            if (owner.isBlank() || owner != SelfAccount.wxid(context)) {
                XToast.show(context, "当前登录账号已变化，请重新打开")
                return@XBottomBar
            }
            val saved = runCatching { policy.save(chat.groupActivity, owner) }.getOrElse {
                XToast.show(context, it.message ?: "群聊设置保存失败")
                return@XBottomBar
            }
            if (!enabled && feature.enabled) onToggle(feature.id, false)
            onText(XSettings.KEY_GROUP_ACTIVITY, saved)
            if (enabled && !feature.enabled) onToggle(feature.id, true)
            onBack()
        }
    }) {
        unavailableNotice(feature, "当前微信版本无法读取群资料或插入本地提示。")
        featureMaster(feature, checked = enabled, onChange = { enabled = it })
        group(title = "提醒事件") {
            XSwitchRow("群昵称变化", "包括设置、修改和清除群昵称", XIcons.Edit, policy.rename, controls) {
                policy = policy.copy(rename = it)
            }
            XSwitchRow("成员退群", "主动退出和被移出统一提示退群", XIcons.Members, policy.leave, controls) {
                policy = policy.copy(leave = it)
            }
        }
        group(title = "通用设置") {
            XTextFieldRow("时间格式", summary = "本机提示与本人发送共用，按确认时间显示。需要日期可填 yyyy-MM-dd HH:mm:ss",
                    icon = XIcons.Clock, value = policy.timeFormat, placeholder = XSettings.DEFAULT_ANTI_REVOKE_TIME_FORMAT,
                    enabled = controls, onValueChange = { policy = policy.copy(timeFormat = it) })
        }
        group(title = "本机提示 · 仅自己可见") {
            XArrowRow("选择群聊", summary(policy.local), icon = XIcons.Members,
                    enabled = controls && !operation.busy, onClick = { choose(false) })
            GroupNoticeEditor(policy.localTemplates, controls) {
                policy = policy.copy(localTemplates = it)
            }
        }
        group(title = "本人发送 · 全群可见") {
            XSwitchRow("自动发送", "使用本人微信发送文字。两份名单重合时只发送一次，不再插入本机提示。",
                    XIcons.Send, policy.autoSend, controls && (policy.autoSend || TextMessageSender.available())) {
                policy = policy.copy(autoSend = it)
            }
            XArrowRow("选择群聊", summary(policy.send), icon = XIcons.Members,
                    enabled = controls && policy.autoSend && !operation.busy, onClick = { choose(true) })
            GroupNoticeEditor(policy.sendTemplates, controls) {
                policy = policy.copy(sendTemplates = it)
            }
            if (!TextMessageSender.available()) XTextRow("文字发送接口暂不可用")
        }
        group {
            XTextRow("检查时机", "打开所选群聊或有新消息时检查。首次只记录，重启或修改设置后重新记录，提醒可能延迟。")
            if (operation.busy) XTextRow(operation.label)
        }
        featureFooter(feature)
    }
    dialogs.Render()
}

/** 本机和群内提示分别保存各事件的模板。 */
@Composable
private fun GroupNoticeEditor(templates: Map<GroupNotice, String>, enabled: Boolean,
                              onChange: (Map<GroupNotice, String>) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val events = GroupNotice.entries
    val event = events.getOrNull(index) ?: events.first()
    val count = templates.values.count { it.isNotBlank() }
    XExpandRow("提示模板", if (count == 0) "使用默认文案" else "已自定义 $count 项", XIcons.Notes, expanded) {
        expanded = !expanded
    }
    if (!expanded) return
    XDropdownRow("提示事件", items = events.map { it.title }, selectedIndex = index.coerceIn(events.indices),
            onSelectedIndexChange = { index = it })
    key(event) {
        val variables = remember(event) { event.variables.map { (token, label) -> XTemplateVariable(token, label) } }
        XVariableTextFieldRow("提示文案", summary = "点击变量插入，留空使用默认文案",
                value = templates[event].orEmpty(), variables = variables, placeholder = event.defaultText,
                enabled = enabled) { text ->
            onChange(if (text.isEmpty()) templates - event else templates + (event to text))
        }
    }
    XTextRow("变量说明", if (event == GroupNotice.RENAME)
        "原群昵称为空时使用微信昵称。清空群昵称后，新群昵称显示「未设置」。"
        else "原群昵称为空时使用微信昵称。群人数为退群后的总人数。")
}
