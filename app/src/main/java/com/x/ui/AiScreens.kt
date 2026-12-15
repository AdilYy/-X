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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.ScrollBehavior

/** 会话回复状态的一行文字：阶段、排队条数与更新时间。 */
internal fun replyStatusText(status: AiReplyStatus): String = buildString {
    append(status.state.label)
    if (status.queued > 1) append("（排队 ").append(status.queued).append(" 条）")
    if (!status.state.active) {
        append(" · ")
        append(Instant.ofEpochMilli(status.at).atZone(ZoneId.systemDefault()).format(REPLY_CLOCK))
    }
}

private val REPLY_CLOCK = DateTimeFormatter.ofPattern("HH:mm")

internal object AiUiWork {
    private val main = Handler(Looper.getMainLooper())
    private val worker = AiWorkQueue({ check(main.post(it)) { "设置页面已关闭" } })
    fun <T> run(call: AiCall? = null, block: () -> T, callback: (Result<T>) -> Unit): AiCancellation =
            worker.submit(call, block = block, callback = callback)
}

@Composable
internal fun AiHomeScreen(features: List<FeatureUi>, scrollBehavior: ScrollBehavior, topInset: Dp, contentBottomPadding: Dp,
                          onOpen: (FeatureUi) -> Unit, onOpenSettings: () -> Unit, onToggle: (String, Boolean) -> Unit,
                          active: Boolean = true, onOpenApi: () -> Unit = {}) {
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        item(key = "ai_usage") { AiUsageCards(active) }
        val aiFeatures = features.filter { it.kind == FeatureKind.AI }
        if (aiFeatures.isNotEmpty()) group(title = "AI") {
            aiFeatures.forEach { feature -> FeatureRow(feature, onOpen = onOpen, onToggle = onToggle) }
            XArrowRow("AI 接口", "对话模型的地址、密钥与 User-Agent", icon = XIcons.Settings, onClick = onOpenSettings)
        }
        group(title = "接口") {
            val api = features.firstOrNull { it.kind == FeatureKind.API }
            if (api != null) FeatureRow(api, onOpen = { onOpenApi() }, onToggle = onToggle)
            else XArrowRow("接口", "地址、参数与密钥，返回内容自动解析", icon = XIcons.Link, onClick = onOpenApi)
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
    var prompt by remember(owner, feature.id) { mutableStateOf(if (reply) store.prompt() else store.summaryPrompt()) }
    var contextCount by remember(owner) { mutableStateOf(store.replyContext().toString()) }
    var options by remember(owner) { mutableStateOf(store.replyPreferences()) }
    var overrides by remember(owner) { mutableStateOf(emptyMap<String, ConversationPreferences>()) }
    var selectedConversation by remember(owner) { mutableStateOf("") }
    var countOverride by remember(owner) { mutableStateOf("") }
    val validOverride = selectedConversation !in recipients || countOverride.isBlank() || (countOverride.toIntOrNull() ?: 0) > 0
    val capability = if (reply) AiCapability.CHAT else AiCapability.SUMMARY
    var modelLabel by remember(capability) { mutableStateOf("正在读取") }
    DisposableEffect(store, capability, AiUiConfigChanges.revision) {
        val task = AiUiWork.run(block = {
            val route = store.resolve(capability)
            val mode = if (capability in store.routes()) "单独指定" else "跟随默认"
            "${route.profile.name} · ${route.model.id} · $mode"
        }) { result ->
            modelLabel = result.getOrDefault("不可用，请在 AI 接口中检查服务和模型")
        }
        onDispose { task.cancel() }
    }
    var conversations by remember(owner) { mutableStateOf(emptyList<AiConversation>()) }
    var loaded by remember(owner) { mutableStateOf(false) }
    var status by remember(owner) { mutableStateOf("") }
    var states by remember(owner) { mutableStateOf(emptyMap<String, AiReplyStatus>()) }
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
        XBottomBar("保存设置", enabled = !operation.busy && (!reply || validOverride && contextCount.toIntOrNull()?.let { it > 0 } == true), onPrimary = {
            operation.run("正在保存", block = {
                check(owner.isNotBlank() && owner == SelfAccount.wxid(context)) { "当前登录账号已变化" }
                if (reply) {
                    check(loaded || recipients.isEmpty()) { "请先读取回复对象" }
                    store.saveReply(owner, recipients, prompt, contextCount.toInt(), options, overrides.filterKeys { it in recipients })
                } else store.saveSummaryPrompt(prompt)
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
        group(title = "模型与数据") {
            XTextRow("当前模型", modelLabel, icon = if (reply) XIcons.Messages else XIcons.Notes)
            XTextRow("发送给模型", if (reply) "所选会话中的提问、上下文、图片及可读引用、文件和链接内容"
                    else "所选时段的消息、发言者及时间等信息，图片和音视频仅统计数量", icon = XIcons.Info)
            if (reply) XTextRow("联网与接口", if (options.apiTools)
                    "搜索词和网页请求会发往对应服务，获准调用的通用接口也会收到请求参数。"
                    else "搜索词和网页请求会发往对应服务。通用接口调用已关闭。", icon = XIcons.Link)
        }
        if (reply) {
            group(title = "回复设置") {
                XArrowRow("回复对象", "已选 ${recipients.size} 个好友或群聊", icon = XIcons.Members,
                        enabled = enabled && loaded && !operation.busy, onClick = {
                    dialogs.recipients(conversations.filter { it.canAutoReply }.map { it.choice() }, recipients) { selected ->
                        recipients = selected
                        if (selectedConversation !in selected) {
                            selectedConversation = ""
                            countOverride = ""
                        }
                    }
                })
                XSwitchRow("仅系统 @我", "关闭时也识别手打或复制的 @本人昵称", icon = XIcons.Members,
                        checked = options.strictMention, enabled = !operation.busy,
                        onCheckedChange = { options = options.copy(strictMention = it) })
                XSwitchRow("合并连续文字", "同一人 1.5 秒内的最多 4 条文字合并回复", icon = XIcons.Messages,
                        checked = options.combine, enabled = !operation.busy,
                        onCheckedChange = { options = options.copy(combine = it) })
                XArrowRow("自定义提示词", prompt.replace('\n', ' ').take(48).ifBlank { "使用默认提示词" },
                        icon = XIcons.Notes, enabled = enabled && !operation.busy, onClick = {
                    dialogs.edit("自定义提示词", prompt, hint = AiText.DEFAULT_REPLY_PROMPT, multiline = true,
                            description = "留空使用默认提示词，返回页面后保存生效。") { text ->
                        prompt = text.trim().takeIf { it != AiText.DEFAULT_REPLY_PROMPT }.orEmpty()
                    }
                })
                XSwitchRow("调用通用 API", "允许模型调用已勾选“允许 AI 调用”的接口", icon = XIcons.Settings,
                        checked = options.apiTools, enabled = enabled && !operation.busy, onCheckedChange = { options = options.copy(apiTools = it) })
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
            group(title = "单独设置") {
                val rows = conversations.filter { it.id in recipients }
                XArrowRow("选择会话", "留空的设置跟随全局", icon = XIcons.Messages,
                        value = rows.firstOrNull { it.id == selectedConversation }?.name ?: "未选择",
                        enabled = !operation.busy && rows.isNotEmpty()) {
                    dialogs.choose("选择会话", rows.map { it.choice() }, selectedConversation) { id ->
                        val item = overrides[id] ?: store.conversationPreferences(owner, id)
                        overrides = overrides + (id to item)
                        selectedConversation = id
                        countOverride = item.context?.toString().orEmpty()
                    }
                }
                val id = selectedConversation
                val item = overrides[id]
                if (item != null && id in recipients) {
                    XArrowRow("会话提示词", item.prompt.take(48).ifBlank { "跟随全局" }, icon = XIcons.Notes,
                            enabled = !operation.busy) {
                        dialogs.edit("会话提示词", item.prompt, hint = "跟随全局", multiline = true) {
                            overrides = overrides + (id to item.copy(prompt = it.trim()))
                        }
                    }
                    XTextFieldRow("会话上下文条数", value = countOverride, placeholder = "跟随全局",
                            keyboardType = KeyboardType.Number, enabled = !operation.busy,
                            supportingText = { if (validOverride) null else "请输入正整数或留空" },
                            onValueChange = {
                                countOverride = it
                                if (it.isBlank() || (it.toIntOrNull() ?: 0) > 0)
                                    overrides = overrides + (id to item.copy(context = it.toIntOrNull()))
                            })
                    XArrowRow("清空此会话上下文", "立即生效，保留聊天记录", icon = XIcons.Delete,
                            enabled = !operation.busy && service != null) {
                        operation.start("正在清空上下文", { done -> service!!.clearReplyContext(owner, id, done) }) { result ->
                            XToast.show(context, result.fold({ "已清空上下文" }, { "清空失败" }))
                        }
                    }
                }
            }
            group(title = "工具上限 · 每条回复") {
                val limits = options.limits
                ToolLimitRow("调用轮数", 2..12, limits.rounds, !operation.busy) {
                    options = options.copy(limits = limits.copy(rounds = it))
                }
                ToolLimitRow("调用总次数", 1..24, limits.calls, !operation.busy) {
                    options = options.copy(limits = limits.copy(calls = it))
                }
                ToolLimitRow("媒体生成次数", 1..3, limits.media, !operation.busy) {
                    options = options.copy(limits = limits.copy(media = it))
                }
            }
            group(title = "运行状态") {
                XArrowRow("最近失败", "当前账号本次运行的最近 20 次失败", icon = XIcons.Warning) {
                    val entries = service?.recentReplyFailures(owner).orEmpty()
                    dialogs.information("最近失败", entries.joinToString("\n").ifEmpty { "暂无失败记录" })
                }
                XArrowRow("回复状态", "查看所选会话的处理状态", icon = XIcons.Diagnostics, onClick = {
                    dialogs.information("回复状态", states.entries.filter { it.key in recipients }.sortedByDescending { it.value.at }.joinToString("\n") {
                        "${conversations.firstOrNull { row -> row.id == it.key }?.name ?: it.key}：${replyStatusText(it.value)}"
                    }.ifBlank { "所选会话正在等待新消息" })
                })
            }
        }
        if (!reply) {
            group(title = "总结设置") {
                XArrowRow("总结要求", prompt.replace('\n', ' ').take(48).ifBlank { "使用默认总结要求" },
                        icon = XIcons.Notes, enabled = enabled && !operation.busy, onClick = {
                    dialogs.edit("总结要求", prompt, hint = AiText.DEFAULT_SUMMARY_PROMPT, multiline = true,
                            description = "留空使用默认要求，返回页面后保存生效。请保留【核心摘要】等四个段标题，缺少对应段落的卡片会显示「本时段没有这一项」。") { text ->
                        prompt = text.trim().takeIf { it != AiText.DEFAULT_SUMMARY_PROMPT }.orEmpty()
                    }
                })
            }
        }
        if (reply && !operation.busy && !loaded) group {
            XArrowRow("重新读取回复对象", status.ifBlank { "读取会话列表" }, icon = XIcons.Refresh, onClick = ::load)
        }
        group {
            XHelpContent(when {
                    reply -> "处理当前登录并开启自动回复之后的新文字、图片、可读引用与链接，群聊按提及设置触发。暂不识别收到的语音和视频。默认按顺序逐条回复，可开启连续文字合并，本人手动回复、切号或关闭功能会取消未完成任务。\n\n联网搜索与网页读取默认可用，由模型按需调用，没有开关，默认每条回复最多 8 轮、12 次工具调用、2 次媒体生成，以上上限可调整。每条回复最多附带 4 个媒体文件；自动回复按微信聊天口语发送，不使用 Markdown 格式。图片、语音、视频生成模型在“AI 接口”的能力路由里配置，语音模型可不指定由服务选择默认语音，通用接口需分别允许 AI 调用。密钥与固定参数由本地填入接口请求。\n\n接口或媒体失败会报错，不会静默删除图片或工具再重提。默认只发送媒体，明确要求附带歌词、介绍等内容时可同时发送文字；语音只合成用户指定朗读的原文。通用接口返回的音频仍可转换为微信语音，单条最长60秒；视频与文件可保存在本地。上下文可按账号或会话清空，不删除微信聊天。"
                    else -> "长按当前聊天“＋”打开聊天总结。\n\n可选今天、昨天、最近1小时、24小时、7天或自定义时间。总结内容按「总结要求」生成，留空使用默认要求。统计消息类型、小时分布及发言排行，总结文字、引用、链接、文件和小程序卡片中的文字。图片、视频、语音、表情等媒体只统计数量。\n\n文字与图片在结果内切换，无需再次总结。可复制、保存或发送。每次生成独立读取所选时段，关闭弹窗释放本次结果，微信聊天记录保留。"
                }, summary = if (reply) "触发规则与用量" else "长按聊天“＋”快速打开")
        }
        featureFooter(feature)
    }
    dialogs.Render()
}

internal fun AiConversation.choice(): XChoiceOverlay.Choice = XChoiceOverlay.Choice(id, name,
        if (name == id) (if (group) "群聊" else "好友") else id, if (group) "群聊" else "好友")

@Composable
private fun ToolLimitRow(title: String, range: IntRange, value: Int, enabled: Boolean, change: (Int) -> Unit) {
    XDropdownRow(title, icon = XIcons.Tune, items = remember(range) { range.map(Int::toString) },
            selectedIndex = value - range.first, enabled = enabled) { change(it + range.first) }
}
