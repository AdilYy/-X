package com.x.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.x.ai.*
import com.x.api.ApiProfile
import com.x.core.XLog
import com.x.core.XToast
import com.x.feature.wechat.ApiMediaRuntime
import com.x.feature.wechat.UiSupport
import com.x.ui.components.*
import java.io.File
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

private enum class AiDialogStep { ACTIONS, API, RANGE, DATE, GENERATING, FAILED, RESULT, RENDERING, SAVING, SENDING, SENT, UNKNOWN }
private enum class AiResultStyle(val title: String) { TEXT("文字"), IMAGE("图片") }

/** 聊天快捷、范围选择与同一份总结的文字和图片结果。 */
@Composable
internal fun AiConversationDialog(
        show: Boolean, initialTask: AiTask?, conversation: String,
        summaryEnabled: Boolean, replyEnabled: Boolean, replySelected: Boolean, group: Boolean,
        observe: ((AiReplyStatus?) -> Unit) -> AiCancellation,
        generate: (AiTask, AiTimeRange?, (String) -> Unit, (Result<AiSummaryResult>) -> Unit) -> AiCancellation,
        send: (String, (Result<Boolean>) -> Unit) -> AiCancellation,
        toggleReply: (Boolean, (Result<Boolean>) -> Unit) -> AiCancellation,
        onDismiss: () -> Unit, onDismissFinished: () -> Unit,
        conversationReady: Boolean = true,
        talker: String = "",
        apiEnabled: Boolean = false,
        sendText: (String, (Result<Boolean>) -> Unit) -> AiCancellation = { _, callback ->
            callback(Result.failure(IllegalStateException("文字发送通道未就绪"))); AiCancellation {}
        },
        sendImage: (File, (Result<Boolean>) -> Unit) -> AiCancellation = { _, callback ->
            callback(Result.failure(IllegalStateException("图片发送通道未就绪"))); AiCancellation {}
        }, clearReplyContext: (((Result<Unit>) -> Unit) -> AiCancellation)? = null
) {
    val context = LocalContext.current
    val operation = remember { AiUiOperation() }
    var step by remember { mutableStateOf(if (initialTask == null) AiDialogStep.ACTIONS else AiDialogStep.RANGE) }
    var task by remember { mutableStateOf(initialTask ?: AiTask.SUMMARY) }
    var selected by remember { mutableStateOf(replySelected) }
    var replyState by remember { mutableStateOf<AiReplyStatus?>(null) }
    var preset by remember { mutableIntStateOf(0) }
    var output by remember { mutableStateOf(AiResultStyle.TEXT) }
    var range by remember { mutableStateOf(AiTimeRange.recent(1)) }
    var generatedRange by remember { mutableStateOf<AiTimeRange?>(null) }
    var result by remember { mutableStateOf("") }
    var document by remember { mutableStateOf<AiSummaryDocument?>(null) }
    var image by remember { mutableStateOf<AiReportImageFile?>(null) }
    var message by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf("") }
    var editStart by remember { mutableStateOf(true) }
    var date by remember { mutableStateOf(LocalDateTime.now()) }
    val apiChannel = remember { ApiMediaRuntime.current }
    var apiSnapshot by remember { mutableStateOf<Pair<List<ApiProfile>, String>?>(null) }
    var apiCall by remember { mutableStateOf<AiCancellation?>(null) }
    // 今天与三个常用跨度，再留自定义；6 小时、12 小时与 24 小时重叠，已删掉。
    val presets = listOf("今天", "最近1小时", "最近24小时", "最近7天")
    val labels = presets + "自定义"
    fun presetRange(index: Int): AiTimeRange = when (index) {
        0 -> AiTimeRange.today()
        1 -> AiTimeRange.recent(1)
        2 -> AiTimeRange.recent(24)
        else -> AiTimeRange.recent(168)
    }
    val colors = MiuixTheme.colorScheme
    val imageColors = AiReportColors(colors.surface.toArgb(), colors.surfaceContainer.toArgb(), colors.onSurface.toArgb(),
            colors.onSurfaceVariantSummary.toArgb(), colors.primary.toArgb())
    fun close() { operation.cancel(); onDismiss() }
    fun back() {
        operation.cancel(); message = ""
        step = when {
            step == AiDialogStep.API -> AiDialogStep.ACTIONS
            step == AiDialogStep.RENDERING && document != null -> { output = AiResultStyle.TEXT; AiDialogStep.RESULT }
            step == AiDialogStep.DATE -> AiDialogStep.RANGE
            task == AiTask.SUMMARY && step in listOf(AiDialogStep.GENERATING, AiDialogStep.FAILED, AiDialogStep.RESULT) -> AiDialogStep.RANGE
            initialTask == null && step == AiDialogStep.RANGE -> AiDialogStep.ACTIONS
            else -> { close(); step }
        }
    }
    /** 点空白与返回手势：执行中忽略，其余按返回逐级退出。 */
    fun dismissByGesture() {
        when (step) {
            AiDialogStep.GENERATING, AiDialogStep.RENDERING, AiDialogStep.SAVING, AiDialogStep.SENDING -> Unit
            else -> back()
        }
    }
    fun copy() {
        val body = if (task == AiTask.SUMMARY) document?.plainText().orEmpty() else result
        message = if (UiSupport.copy(context, task.title, body)) "已复制" else "复制失败"
    }
    fun renderImage() {
        val content = document ?: return
        output = AiResultStyle.IMAGE
        if (image != null) { step = AiDialogStep.RESULT; return }
        step = AiDialogStep.RENDERING; message = ""
        val call = AiCall()
        val started = System.nanoTime()
        operation.run("正在生成图片", call, { AiReportImage.generate(context, content, imageColors, call::check) }) { response ->
            XLog.trace("X/AI-Report", "renderMs=${(System.nanoTime() - started) / 1_000_000} ok=${response.isSuccess}")
            response.onSuccess { image = it }
                    .onFailure { output = AiResultStyle.TEXT; message = it.message ?: "图片生成失败，文字结果已保留" }
            step = AiDialogStep.RESULT
        }
    }
    fun begin() {
        if (task == AiTask.SUMMARY && !conversationReady) { message = "会话尚未就绪，请稍候或返回重试"; return }
        val chosen = if (task == AiTask.SUMMARY) runCatching {
            (if (preset >= presets.size) range else presetRange(preset)).also { it.validate() }
        }.getOrElse { message = "请选择有效起止时间，最长30天"; return } else null
        val chosenConversation = conversation
        generatedRange = chosen
        image?.let { old -> AiUiWork.run(block = { old.file.delete() }, callback = {}) }; image = null
        document = null; result = ""; step = AiDialogStep.GENERATING; message = ""
        progress = "正在读取并整理文字…"
        operation.start("正在生成", { callback -> generate(task, chosen,
                { if (show && step == AiDialogStep.GENERATING) progress = it }, callback) }) { response ->
            response.onSuccess { value ->
                result = value.text
                if (task == AiTask.READ) step = AiDialogStep.RESULT
                else {
                    progress = "正在排版"
                    val layoutStarted = System.nanoTime()
                    operation.run("正在排版", block = {
                        AiSummaryReport(chosenConversation, chosen, value.text, value.stats, group).document()
                    }) { prepared ->
                        prepared.onSuccess {
                            XLog.trace("X/AI-Report", "layoutMs=${(System.nanoTime() - layoutStarted) / 1_000_000} " +
                                    "textChars=${value.text.length}")
                            document = it
                            if (output == AiResultStyle.IMAGE) renderImage() else step = AiDialogStep.RESULT
                        }.onFailure { message = it.message ?: "结果排版失败"; step = AiDialogStep.FAILED }
                    }
                }
            }.onFailure { message = it.message ?: "生成失败"; step = AiDialogStep.FAILED }
        }
    }
    fun saveImage() {
        val current = image ?: return
        if (android.os.Build.VERSION.SDK_INT < 29) {
            val activity = context.reportActivity() ?: run { message = "保存页面不可用"; return }
            val requestCode = 0x58414905
            val intent = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "image/png"
                putExtra(android.content.Intent.EXTRA_TITLE, "聊天总结.png")
                addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            if (!HostResultBridge.prepare(activity, requestCode) { picked ->
                val uri = picked?.data
                if (uri == null) step = AiDialogStep.RESULT
                else if (show && image === current) operation.run("正在保存图片", block = {
                    requireNotNull(context.contentResolver.openOutputStream(uri)).use { out -> current.file.inputStream().use { it.copyTo(out) } }
                }) { response -> step = AiDialogStep.RESULT; message = response.fold({ "图片已保存" }, { "图片保存失败，可重试" }) }
            }) { message = "图片保存通道未就绪"; return }
            step = AiDialogStep.SAVING
            try { @Suppress("DEPRECATION") activity.startActivityForResult(intent, requestCode) }
            catch (_: Exception) { HostResultBridge.cancel(requestCode); step = AiDialogStep.RESULT; message = "无法打开图片保存位置" }
        } else {
            step = AiDialogStep.SAVING; message = ""
            val call = AiCall()
            operation.run("正在保存图片", call, { AiReportImage.saveToAlbum(context, current, call::check) }) { response ->
                step = AiDialogStep.RESULT
                message = response.fold({ "图片已保存到相册 Pictures/ChatSummaries" }, { it.message ?: "图片保存失败，可重试" })
            }
        }
    }
    fun sendResult() {
        step = AiDialogStep.SENDING; message = ""
        operation.start("正在提交", { callback ->
            if (output == AiResultStyle.IMAGE) sendImage(requireNotNull(image).file, callback)
            else send(requireNotNull(document).plainText(), callback)
        }) { response ->
            step = if (response.getOrNull() == true) AiDialogStep.SENT else AiDialogStep.UNKNOWN
            message = if (step == AiDialogStep.SENT) "已交给微信处理，请在原会话核对发送状态"
                    else response.exceptionOrNull()?.message ?: "未确认提交成功，请先查看原会话"
        }
    }
    LaunchedEffect(replySelected) { if (step == AiDialogStep.ACTIONS) selected = replySelected }
    DisposableEffect(Unit) {
        val subscription = observe { replyState = it }
        onDispose {
            subscription.cancel(); operation.cancel(); apiCall?.cancel(); HostResultBridge.cancel(0x58414905)
            image?.let { old -> AiUiWork.run(block = { old.file.delete() }, callback = {}) }
        }
    }
    LaunchedEffect(Unit) { if (initialTask == AiTask.READ) begin() }
    LaunchedEffect(show) { if (!show) operation.cancel() }
    LaunchedEffect(apiEnabled) {
        val channel = apiChannel ?: return@LaunchedEffect
        if (!apiEnabled || apiSnapshot != null) return@LaunchedEffect
        apiCall = channel.profiles { result -> result.onSuccess { apiSnapshot = it } }
    }
    WindowDialog(show = show, title = when (step) {
        AiDialogStep.ACTIONS -> "智能助手"
        AiDialogStep.API -> "API"
        AiDialogStep.DATE -> if (editStart) "开始时间" else "结束时间"
        AiDialogStep.RESULT, AiDialogStep.SENT, AiDialogStep.UNKNOWN -> "${task.title}结果"
        else -> task.title
    }, summary = conversation, onDismissRequest = { dismissByGesture() }, onDismissFinished = onDismissFinished) {
        val actions: @Composable ColumnScope.() -> Unit = {
            when (step) {
                AiDialogStep.ACTIONS -> if (clearReplyContext == null) {
                    XDialogSingleAction("完成", enabled = !operation.busy, onClick = ::close)
                } else XDialogActions("完成", onPrimary = ::close, closeText = "清空上下文", onClose = {
                    operation.start("正在清空上下文", clearReplyContext) { response ->
                        XToast.show(context, response.fold({ "已清空本会话回复上下文" }, { it.message ?: "清空失败" }))
                        message = ""
                    }
                }, enabled = !operation.busy)
                AiDialogStep.API -> Unit
                AiDialogStep.RANGE -> XDialogActions("生成", onPrimary = ::begin, onClose = ::back,
                        closeText = if (initialTask == null) "返回" else "取消")
                AiDialogStep.DATE -> XDialogActions("确定", onPrimary = {
                    val at = date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    range = if (editStart) range.copy(start = at) else range.copy(end = at); step = AiDialogStep.RANGE
                }, onClose = { step = AiDialogStep.RANGE })
                AiDialogStep.GENERATING, AiDialogStep.RENDERING -> XDialogSingleAction("取消", onClick = ::back)
                AiDialogStep.FAILED -> XDialogActions("重试", onPrimary = ::begin, onClose = ::back, closeText = "返回")
                AiDialogStep.RESULT -> if (task == AiTask.READ) XDialogActions("复制", onPrimary = ::copy, onClose = ::close, closeText = "关闭")
                    else XDialogActions("发送", onPrimary = ::sendResult, onClose = ::back, closeText = "返回",
                            secondaryText = if (output == AiResultStyle.TEXT) "复制" else "保存",
                            onSecondary = { if (output == AiResultStyle.TEXT) copy() else saveImage() })
                AiDialogStep.SAVING, AiDialogStep.SENDING -> XDialogSingleAction("正在处理", enabled = false, onClick = {})
                AiDialogStep.SENT, AiDialogStep.UNKNOWN -> XDialogActions("完成", onPrimary = ::close,
                        onClose = { step = AiDialogStep.RESULT }, closeText = "返回")
            }
        }
        if (step == AiDialogStep.RESULT && task == AiTask.SUMMARY) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                XTabs(AiResultStyle.entries.map { it.title }, output.ordinal,
                        onSelected = { if (AiResultStyle.entries[it] == AiResultStyle.IMAGE) renderImage() else output = AiResultStyle.TEXT },
                        horizontalPadding = 0.dp)
                if (output == AiResultStyle.IMAGE) image?.let { AiReportImagePreview(it, Modifier.weight(1f, fill = false)) }
                else document?.let { AiSummaryContent(it, Modifier.weight(1f, fill = false)) }
                if (message.isNotBlank()) AiSupportingText(message)
                actions()
            }
        } else XDialogForm(actionsSpacing = if (step == AiDialogStep.API) 0.dp else 16.dp, actions = actions) {
            when (step) {
                AiDialogStep.ACTIONS -> {
                    XArrowRow("聊天总结", if (summaryEnabled) "选择时间，整理聊天" else "请先在设置中开启", icon = XIcons.Notes,
                            enabled = summaryEnabled && !operation.busy, onClick = { task = AiTask.SUMMARY; step = AiDialogStep.RANGE; message = "" })
                    XArrowRow("调用 API", if (apiEnabled) "选择接口生成结果" else "请先在设置中开启", icon = XIcons.Link,
                            enabled = apiEnabled && !operation.busy, onClick = { step = AiDialogStep.API; message = "" })
                    XSwitchRow("自动回复", if (!replyEnabled) "请先在设置中开启" else if (group) "本群仅 @我时回复" else "回复此好友的新文字",
                            icon = XIcons.Members, checked = selected, enabled = replyEnabled && !operation.busy, onCheckedChange = { value ->
                                operation.start("正在保存", { callback -> toggleReply(value, callback) }) { response ->
                                    response.onSuccess { selected = it; message = if (it) "本会话已开启" else "本会话已关闭" }
                                            .onFailure { message = it.message ?: "保存失败" }
                                }
                            })
                    if (selected && replyEnabled) AiSupportingText(replyState?.let(::replyStatusText) ?: "等待新消息")
                    if (operation.busy && operation.label != "正在清空上下文") XProgressCard(operation.label)
                }
                AiDialogStep.API -> ApiQuickPanel(talker = talker, enabled = apiEnabled && !operation.busy,
                        sendText = sendText, onClose = ::back, initial = apiSnapshot, onLoaded = { apiSnapshot = it })
                AiDialogStep.RANGE -> if (task == AiTask.SUMMARY) {
                    XDropdownRow("时间范围", items = labels, selectedIndex = preset, onSelectedIndexChange = {
                        preset = it; message = ""; if (it < presets.size) range = presetRange(it)
                    })
                    if (preset >= presets.size) {
                        XArrowRow("开始", AiTimeRange.format(range.start), icon = XIcons.Clock, onClick = {
                            editStart = true; date = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(range.start), ZoneId.systemDefault()); step = AiDialogStep.DATE
                        })
                        XArrowRow("结束", AiTimeRange.format(range.end), icon = XIcons.Clock, onClick = {
                            editStart = false; date = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(range.end), ZoneId.systemDefault()); step = AiDialogStep.DATE
                        })
                    }
                    AiSupportingText("按聊天总结设置里的「总结要求」生成，会统计所选时段内全部消息；媒体不读取内容。")
                    XTabs(AiResultStyle.entries.map { it.title }, output.ordinal,
                            onSelected = { output = AiResultStyle.entries[it] }, horizontalPadding = 0.dp)
                    AiSupportingText("最长30天；文字和图片使用同一份总结结果。")
                } else AiSupportingText("将这条消息整理为简短要点。")
                AiDialogStep.DATE -> AiDateTimePicker(date) { date = it }
                AiDialogStep.GENERATING, AiDialogStep.RENDERING, AiDialogStep.SAVING, AiDialogStep.SENDING -> {
                    val shown = when (step) {
                        AiDialogStep.GENERATING -> Triple(progress, AiProgress.hint(progress), AiProgress.fraction(progress))
                        AiDialogStep.RENDERING -> Triple("正在绘制完整总结图片", "单张多栏排版，在本机生成。", AiProgress.fraction("正在排版"))
                        AiDialogStep.SAVING -> Triple("正在保存总结图片", "写入相册后即可查看。", .97f)
                        else -> Triple("正在发送", "处理完成后请在原会话核对。", 1f)
                    }
                    XProgressCard(shown.first, shown.second, shown.third)
                }
                AiDialogStep.FAILED -> {
                    Text(if (message.contains("没有") && message.contains("消息")) "所选时间段没有文字消息" else "本次未能生成", style = MiuixTheme.textStyles.headline2)
                    AiSupportingText(message); generatedRange?.let { AiSupportingText(it.label()) }
                }
                AiDialogStep.RESULT -> AiSummaryPreview(result)
                AiDialogStep.SENT, AiDialogStep.UNKNOWN -> Unit
            }
            if (message.isNotBlank() && step != AiDialogStep.FAILED) AiSupportingText(message)
        }
    }
}

@Composable
internal fun AiSummaryPreview(text: String) { SelectionContainer { Text(text.trim(), style = MiuixTheme.textStyles.paragraph) } }

internal fun android.content.Context.reportActivity(): android.app.Activity? {
    var current: android.content.Context? = this
    repeat(16) { if (current is android.app.Activity) return current; current = (current as? android.content.ContextWrapper)?.baseContext ?: return null }
    return null
}

@Composable
private fun AiDateTimePicker(value: LocalDateTime, onChange: (LocalDateTime) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    // 换年或换月时先把日收敛到目标月的合法范围内，避免 31 日进入只有 28 天的月份。
    val resized = { year: Int, month: Int ->
        val length = YearMonth.of(year, month).lengthOfMonth()
        value.withDayOfMonth(1).withYear(year).withMonth(month).withDayOfMonth(minOf(value.dayOfMonth, length))
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        XTabs(listOf("日期", "时间"), tab, { tab = it }, horizontalPadding = 0.dp)
        Row(Modifier.fillMaxWidth()) {
            if (tab == 0) {
                NumberPicker(value.year, { onChange(resized(it, value.monthValue)) }, Modifier.weight(1f), range = 2011..LocalDateTime.now().year + 1,
                        visibleItemCount = 3, textStyle = MiuixTheme.textStyles.main)
                NumberPicker(value.monthValue, { onChange(resized(value.year, it)) }, Modifier.weight(1f), range = 1..12, label = { "${it}月" },
                        visibleItemCount = 3, textStyle = MiuixTheme.textStyles.main)
                NumberPicker(value.dayOfMonth, { onChange(value.withDayOfMonth(it)) }, Modifier.weight(1f), range = 1..YearMonth.of(value.year, value.month).lengthOfMonth(),
                        label = { "${it}日" }, visibleItemCount = 3, textStyle = MiuixTheme.textStyles.main)
            } else {
                NumberPicker(value.hour, { onChange(value.withHour(it)) }, Modifier.weight(1f), range = 0..23, label = { "${it}时" }, visibleItemCount = 3)
                NumberPicker(value.minute, { onChange(value.withMinute(it)) }, Modifier.weight(1f), range = 0..59, label = { "${it}分" }, visibleItemCount = 3)
            }
        }
        AiSupportingText(AiTimeRange.format(value.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()))
    }
}
