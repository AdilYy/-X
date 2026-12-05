package com.x.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import com.x.ai.*
import com.x.core.XToast
import com.x.feature.wechat.WeChatFeatures
import com.x.host.SelfAccount
import com.x.ui.components.*
import top.yukonga.miuix.kmp.basic.ScrollBehavior

internal object AiUiWork {
    private val main = Handler(Looper.getMainLooper())
    private val worker = AiWorkQueue({ check(main.post(it)) { "设置页面已关闭" } })
    fun <T> run(call: AiCall? = null, block: () -> T, callback: (Result<T>) -> Unit): AiCancellation =
            worker.submit(call, block = block, callback = callback)
}

@Composable
internal fun AiHomeScreen(features: List<FeatureUi>, scrollBehavior: ScrollBehavior, topInset: Dp, contentBottomPadding: Dp,
                          onOpen: (FeatureUi) -> Unit, onOpenSettings: () -> Unit, onToggle: (String, Boolean) -> Unit,
                          active: Boolean = true) {
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        item(key = "ai_usage") { AiUsageCards(active) }
        group(title = "功能") {
            features.forEach { feature -> FeatureRow(feature, onOpen = onOpen, onToggle = onToggle) }
        }
        group(title = "配置") {
            XArrowRow("接口配置", "管理多个 API、模型与 User-Agent", icon = XIcons.Settings, onClick = onOpenSettings)
        }
    }
}

@Composable
internal fun AiFeatureScreen(
        feature: FeatureUi, scrollBehavior: ScrollBehavior, topInset: Dp, contentBottomPadding: Dp,
        onToggle: (Boolean) -> Unit, onBack: () -> Unit
) {
    val context = LocalContext.current
    val store = remember(context) { AiStore(context) }
    val service = AiRuntime.current
    val owner = SelfAccount.wxid(context)
    val reply = feature.id == WeChatFeatures.AI_REPLY.id
    var enabled by remember(owner, feature.id) { mutableStateOf(feature.enabled) }
    var recipients by remember(owner) { mutableStateOf(store.contacts(owner)) }
    var prompt by remember(owner) { mutableStateOf(store.prompt()) }
    var contextCount by remember(owner) { mutableStateOf(store.replyContext().toString()) }
    var conversations by remember(owner) { mutableStateOf(emptyList<AiConversation>()) }
    var loaded by remember(owner) { mutableStateOf(false) }
    var status by remember(owner) { mutableStateOf("") }
    var states by remember(owner) { mutableStateOf(emptyMap<String, AiReplyState>()) }
    val dialogs = remember(owner, feature.id) { XUiDialogs() }
    val operation = remember(owner, feature.id) { AiUiOperation() }
    fun load() {
        if (service == null) { status = "请在微信中打开设置，加载 AI 通道后重试"; return }
        operation.start("正在读取会话", { callback -> service.conversations(reply, callback) }) { result ->
            result.onSuccess { values ->
                conversations = values; loaded = true
                if (reply) recipients = recipients.intersect(values.filter { it.canAutoReply }.map { it.id }.toSet())
                status = ""
            }.onFailure { status = ""; XToast.show(context, it.message ?: "读取失败") }
        }
    }
    DisposableEffect(service, owner, feature.id) {
        if (reply) load()
        val observer = if (reply) service?.observeReplies(owner) { states = it } else null
        onDispose { operation.cancel(); observer?.cancel() }
    }
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding, bottomBar = {
        XBottomBar("保存设置", enabled = !operation.busy && (!reply || contextCount.toIntOrNull()?.let { it > 0 } == true), onPrimary = {
            operation.run("正在保存", block = {
                check(owner.isNotBlank() && owner == SelfAccount.wxid(context)) { "当前登录账号已变化" }
                if (reply) {
                    check(loaded || recipients.isEmpty()) { "请先读取回复对象" }
                    store.saveReply(owner, recipients, prompt, contextCount.toInt())
                }
                AiRuntime.cancelAll()
            }) { response ->
                response.onSuccess { if (enabled != feature.enabled) onToggle(enabled); onBack() }
                        .onFailure { XToast.show(context, it.message ?: "保存失败") }
            }
        })
    }) {
        unavailableNotice(feature, "所需接口尚未就绪")
        group(title = "功能") {
            XSwitchRow(feature.title, feature.summary, icon = feature.listIcon(), checked = enabled,
                    enabled = feature.switchEnabled && !operation.busy, onCheckedChange = { enabled = it })
        }
        if (reply) {
            group(title = "回复设置") {
                XArrowRow("回复对象", "已选 ${recipients.size} 个好友或群聊", icon = XIcons.Members,
                        enabled = enabled && loaded && !operation.busy, onClick = {
                    dialogs.recipients(conversations.filter { it.canAutoReply }.map { it.choice() }, recipients) { recipients = it }
                })
                XArrowRow("自定义提示词", prompt.replace('\n', ' ').take(48).ifBlank { "使用默认提示词" },
                        icon = XIcons.Notes, enabled = enabled && !operation.busy, onClick = {
                    dialogs.edit("自定义提示词", prompt, hint = AiText.DEFAULT_REPLY_PROMPT, multiline = true,
                            description = "留空使用默认提示词。") { text ->
                        prompt = text.trim().takeIf { it != AiText.DEFAULT_REPLY_PROMPT }.orEmpty()
                    }
                })
                XTextFieldRow("上下文条数", icon = XIcons.Messages, value = contextCount, placeholder = "100", enabled = enabled && !operation.busy,
                        keyboardType = KeyboardType.Number,
                        supportingText = { if (it.toIntOrNull()?.let { count -> count > 0 } == true) null else "请输入正整数" },
                        onValueChange = { contextCount = it })
                XArrowRow("清空上下文", "清除当前账号的全部回复上下文", icon = XIcons.Delete,
                        enabled = !operation.busy && service != null) {
                    operation.start("正在清空上下文", { callback -> requireNotNull(service).clearReplyContext(owner, null, callback) }) { response ->
                        XToast.show(context, response.fold({ "已清空回复上下文" }, { it.message ?: "上下文清空失败" }))
                    }
                }
            }
            if (states.isNotEmpty()) group(title = "运行状态") {
                XArrowRow("回复状态", "查看所选会话的处理状态", icon = XIcons.Diagnostics, onClick = {
                    dialogs.information("回复状态", states.entries.filter { it.key in recipients }.joinToString("\n") {
                        "${conversations.firstOrNull { row -> row.id == it.key }?.name ?: it.key}：${it.value.label}"
                    }.ifBlank { "所选会话正在等待新消息" })
                })
            }
        }
        if (reply && !operation.busy && !loaded) group {
            XArrowRow("重新读取回复对象", status.ifBlank { "读取会话列表" }, icon = XIcons.Refresh, onClick = ::load)
        }
        group {
            XHelpContent(when {
                    reply -> "仅处理当前登录并开启自动回复之后的新文字或群聊真实 @我，重新启动、登录或开启时不会补回停用期间的消息。连续问题按顺序回复，没有人为延迟、冷却或次数额度。\n\n上下文条数可设置，包含可读引用与链接并标明发言者；可清空当前账号全部回复上下文，也可长按聊天“＋”清空本会话，从清空时重新读取，不删除微信聊天。\n\n自定义回复要求控制语言、语气和详细程度。本人手动回复、退出账号、切号或关闭功能会取消未完成任务。设置保存后生效。"
                      else -> "长按当前聊天“＋”打开聊天总结。\n\n可选最近1小时、6小时、12小时、24小时、7天或自定义时间，支持智能摘要、要点、约定、时间线和详细整理。按真实消息统计类型、小时分布及发言排行，总结文字、引用正文和链接资料；图片、视频与语音只统计数量。\n\n文字与图片在结果内切换，无需再次总结；可复制、保存或发送。每次生成独立读取所选时段，关闭弹窗释放本次结果，微信聊天记录保留。"
                }, summary = if (reply) "触发规则与用量" else "长按聊天“＋”快速打开")
        }
        featureFooter(feature)
    }
    dialogs.Render()
}

internal fun AiConversation.choice(): XChoiceOverlay.Choice = XChoiceOverlay.Choice(id, name,
        if (name == id) (if (group) "群聊" else "好友") else id, if (group) "群聊" else "好友")
