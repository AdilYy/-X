package com.x.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import com.x.ai.*
import com.x.diagnostics.HealthState
import com.x.ui.components.XTopBar
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Debug中的真实组件示例页面。 */
class UiPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initial = intent.getStringExtra("screen") ?: "features"
        if (initial == "finish") { finish(); return }
        val mode = if (intent.getBooleanExtra("dark", false)) ThemeMode.DARK else ThemeMode.LIGHT
        setContent {
            XTheme(mode) {
                var screen by remember { mutableStateOf(initial) }
                val scroll = MiuixScrollBehavior()
                val features = remember { previewFeatures() }
                val dialogs = remember { XUiDialogs() }
                if (initial == "image-probe") {
                    val colors = MiuixTheme.colorScheme
                    val palette = AiReportColors(colors.surface.toArgb(), colors.surfaceContainer.toArgb(), colors.onSurface.toArgb(),
                            colors.onSurfaceVariantSummary.toArgb(), colors.primary.toArgb())
                    val probeId = intent.getStringExtra("probeId").orEmpty()
                    if ((colors.surface.luminance() < .5f) == (mode == ThemeMode.DARK)) DisposableEffect(palette, probeId) {
                        val call = AiCall()
                        val job = AiUiWork.run(call, block = {
                            listOf("short", "overflow", "long", "long-name").map { scenario ->
                                val body = when (scenario) {
                                    "short" -> "【主要话题】\n周六上午九点在地铁口集合。"
                                    "overflow" -> "【约定与后续】\n" + (1..47).joinToString("\n") { "事项 $it：备好饮用水，留意天气，出发前确认。😀" }
                                    "long-name" -> "【完整长段落】\n" + "这是一段完整保留人物、金额、时间与地点的虚构说明😀。".repeat(140)
                                    else -> "【主要话题】\n周末计划去郊外散步，集合时间已确认。\n\n【时间线】\n10:00 小林建议周六出发。\n10:12 大家确认上午九点集合。\n\n【约定与后续】\n" +
                                            (1..80).joinToString("\n") { "事项 $it：备好饮用水，留意天气；具体路线出发前确认。😀" }
                                }
                                val title = if (scenario == "long-name") "带有很长群名称和完整中文表情的示例群聊😀".repeat(5) else "周末出行 · 虚构示例"
                                val report = AiSummaryReport(title, AiTimeRange.recent(24), "智能摘要", body, previewSummaryStats())
                                scenario to AiReportImage.generate(this@UiPreviewActivity, report.document(), palette, call::check)
                            }
                        }) { response ->
                            val record = org.json.JSONObject().put("fictional", true).put("probeId", probeId)
                                    .put("dark", mode == ThemeMode.DARK)
                            response.onSuccess { images ->
                                record.put("complete", true).put("images", org.json.JSONArray().apply {
                                    images.forEach { (scenario, image) -> put(org.json.JSONObject().put("case", scenario)
                                            .put("file", image.file.absolutePath).put("width", image.width).put("height", image.height)
                                            .put("columnHeights", org.json.JSONArray(image.columnHeights)).put("pixelBudget", image.pixelBudget)) }
                                })
                            }.onFailure { record.put("complete", false).put("error", it.toString()) }
                            java.io.File(filesDir, "ui-image-probe.json").writeText(record.toString())
                            android.util.Log.i("X-ReportProbe", "complete:$probeId")
                        }
                        onDispose { job.cancel() }
                    }
                }
                Scaffold(topBar = { XTopBar(if (screen == "features") "功能" else "AI 助手", scroll) }) { padding ->
                    when (screen) {
                        "config" -> AiConfigScreen(scroll, padding.calculateTopPadding(), padding.calculateBottomPadding(),
                                onOpenService = { screen = "service" }) { screen = "ai" }
                        "service" -> AiServiceScreen(null, scroll, padding.calculateTopPadding(), padding.calculateBottomPadding()) { screen = "config" }
                        "ai" -> AiHomeScreen(features.filter { it.kind == FeatureKind.AI }, scroll,
                                padding.calculateTopPadding(), padding.calculateBottomPadding(),
                                onOpen = { feature -> screen = when (feature.id) { "ai_auto_reply" -> "reply"; else -> "summary" } },
                                onOpenSettings = { screen = "config" }, onToggle = { _, _ -> })
                        "reply", "summary" -> {
                            val id = when (screen) { "reply" -> "ai_auto_reply"; else -> "ai_chat_summary" }
                            AiFeatureScreen(features.first { it.id == id }, scroll, padding.calculateTopPadding(), padding.calculateBottomPadding(), {}, { screen = "ai" })
                        }
                        else -> FeaturesScreen(features, scroll, padding.calculateTopPadding(), padding.calculateBottomPadding(),
                                onOpen = { }, onToggle = { _, _ -> })
                    }
                }
                if (initial in listOf("picker", "multiple")) {
                    var show by remember { mutableStateOf(true) }
                    val choices = remember { (1..25).map {
                        val group = initial == "multiple" && it % 2 == 0
                        XChoiceOverlay.Choice(if (group) "example_$it@chatroom" else "wxid_example_$it",
                                if (initial == "picker") "模型 $it" else if (group) "示例群聊 $it" else "示例好友 $it",
                                group = if (initial == "picker") "" else if (group) "群聊" else "好友")
                    } }
                    XSelectionDialog(show, if (initial == "picker") "选择模型" else "回复对象", choices, setOf("wxid_example_2"),
                            multiple = initial == "multiple", onSelect = {}, onDismiss = { show = false }, onDismissFinished = { finish() })
                }
                if (initial in listOf("chat", "range", "result", "empty", "progress")) {
                    var show by remember { mutableStateOf(true) }
                    AiConversationDialog(show, if (initial == "chat") null else if (initial in listOf("range", "empty", "progress")) AiTask.SUMMARY else AiTask.READ,
                            "示例会话", true, true, false, false,
                            observe = { it(null); AiCancellation {} },
                            generate = { _, _, _, progress, callback ->
                                if (initial == "progress") progress("正在生成总结，等待模型返回")
                                else callback(if (initial == "empty") Result.failure(IllegalArgumentException("所选时间内没有可读取的文字消息"))
                                        else Result.success(AiSummaryResult("【主要话题】\n周末出行，讨论了地点和集合时间。\n\n【约定与后续】\n周六上午九点在地铁口集合，具体路线待确认。",
                                                if (initial == "range") previewSummaryStats() else null)))
                                AiCancellation {}
                            },
                            send = { _, callback -> callback(Result.success(true)); AiCancellation {} },
                            toggleReply = { value, callback -> callback(Result.success(value)); AiCancellation {} },
                            onDismiss = { show = false }, onDismissFinished = { finish() })
                }
                if (initial.startsWith("connection-")) {
                    var show by remember { mutableStateOf(true) }
                    val request = remember { AiConnectionRequest(if (initial == "connection-models") AiConnectionKind.MODELS else AiConnectionKind.TEST,
                            AiOptions("https://example.invalid", "preview", "示例模型")) }
                    AiConnectionDialog(show, request, onSelect = {}, onDismiss = { show = false }, onDismissFinished = { finish() }, persist = false,
                            execute = { call, _ ->
                                when (initial) {
                                    "connection-progress" -> {
                                        val wait = java.util.concurrent.CountDownLatch(1)
                                        while (!wait.await(100, java.util.concurrent.TimeUnit.MILLISECONDS)) call.check()
                                        emptyList()
                                    }
                                    "connection-error" -> error("接口拒绝访问（403），请检查模型权限与服务要求的 User-Agent")
                                    "connection-models" -> (1..25).map { "示例模型 $it" }
                                    else -> emptyList()
                                }
                            })
                }
                if (initial == "editor") {
                    LaunchedEffect(Unit) { dialogs.edit("回复要求", "", AiText.DEFAULT_REPLY_PROMPT, multiline = true) {} }
                    dialogs.Render()
                }
            }
        }
    }
}

private fun previewSummaryStats(): AiSummaryStats {
    val collector = AiSummaryCollector("self", "example@chatroom", { id, _ ->
        listOf("我", "小林", "阿宁", "陈同学", "周老师", "小周")[id.removePrefix("member").toInt()]
    })
    val start = AiTimeRange.recent(24).start
    val samples = listOf(1 to "示例文字😀", 3 to "<img/>", 43 to "<videomsg/>", 34 to "<voicemsg/>", 47 to "<emoji/>",
            0x1a000031 to "<appmsg><type>2001</type></appmsg>", 49 to "<appmsg><type>2000</type></appmsg>",
            49 to "<appmsg><type>6</type><title>行程文件</title></appmsg>", 49 to "<appmsg><type>5</type><title>路线链接</title><url>https://example.invalid</url></appmsg>")
    for (index in 1..128) {
        val (type, body) = samples[index % samples.size]
        collector.add(AiMessage(index.toLong(), start + index * 600_000L, index % 6 == 0,
                if (index % 6 == 0) body else "member${index % 6}:\n$body", type))
    }
    return collector.snapshot()
}

private fun previewFeatures(): List<FeatureUi> {
    val rows = listOf(
            Triple("anti_revoke", "消息防撤回", FeatureGroup.CHAT),
            Triple("message_time", "消息时间", FeatureGroup.CHAT),
            Triple("voice_forward", "语音转发", FeatureGroup.CHAT),
            Triple("sns_detail", "底部详情", FeatureGroup.MOMENTS),
            Triple("ads", "朋友圈广告", FeatureGroup.ADS),
            Triple("tools", "实用工具", FeatureGroup.OTHER),
            Triple("ai_chat_summary", "聊天总结", FeatureGroup.AI),
            Triple("ai_auto_reply", "AI 自动回复", FeatureGroup.AI)
    )
    return rows.map { (id, title, group) -> FeatureUi(id, title, when (id) {
        "ai_chat_summary" -> "按时间整理聊天要点"
        "ai_auto_reply" -> "好友私聊与群内 @我"
        else -> "设置功能与使用方式"
    }, true, true, "已开启", HealthState.READY, emptyList(), group = group,
            kind = if (group == FeatureGroup.AI) FeatureKind.AI else FeatureKind.GENERIC) }
}
