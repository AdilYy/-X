package com.x.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.x.ai.AiUsageDay
import com.x.ai.AiUsageStore
import com.x.ai.AiUsageTotals
import com.x.ui.components.XDialogSingleAction
import com.x.ui.components.XTextRow
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone

/** AI 页顶部的用量总览卡片，点击展开完整明细。 */
@Composable
internal fun AiUsageCards(active: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val usage = remember(context) { AiUsageStore(context) }
    var snapshot by remember(context) { mutableStateOf<AiUsageTotals?>(null) }
    var daily by remember(context) { mutableStateOf<List<AiUsageDay>>(emptyList()) }
    var error by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val operation = remember { AiUiOperation() }
    fun refresh() {
        operation.run("正在读取 AI 用量", block = { usage.snapshot() }) { response ->
            response.onSuccess { snapshot = it; error = false }.onFailure { error = true }
        }
        daily = usage.daily()
    }
    DisposableEffect(lifecycle, usage, active) {
        val stop = if (active) usage.observe(::refresh) else ({})
        val observer = LifecycleEventObserver { _, event -> if (active && event == Lifecycle.Event.ON_RESUME) refresh() }
        lifecycle.addObserver(observer)
        if (active) refresh()
        onDispose { stop(); lifecycle.removeObserver(observer); operation.cancel() }
    }
    val counts = snapshot
    val pending = if (error) "读取失败" else "读取中…"
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp), insideMargin = PaddingValues(12.dp),
            onClick = { showDetails = true }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("AI 用量", style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium,
                        maxLines = 1, modifier = Modifier.weight(1f))
                Icon(XIcons.ArrowRight, null, Modifier.size(12.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("总 Token", style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Text(counts?.total?.let(::tokens) ?: pending, style = MiuixTheme.textStyles.title1,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    AiUsageBars(daily, Modifier.fillMaxWidth().height(28.dp))
                    AiUsageWeekdays(daily)
                }
            }
            val extra: Pair<String, Long>? = when {
                (counts?.cached ?: 0L) > 0L -> "缓存" to (counts?.cached ?: 0L)
                (counts?.reasoning ?: 0L) > 0L -> "推理" to (counts?.reasoning ?: 0L)
                else -> null
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                AiUsageBar("输入", counts?.input, ratio(counts?.input, counts?.total),
                        MiuixTheme.colorScheme.primary)
                AiUsageBar("输出", counts?.output, ratio(counts?.output, counts?.total),
                        MiuixTheme.colorScheme.primary.copy(alpha = .6f))
                extra?.let { (title, value) ->
                    AiUsageBar(title, value, ratio(value, counts?.total),
                            MiuixTheme.colorScheme.primary.copy(alpha = .35f))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp)
                    .background(MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = .16f)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AiMetric("平均每次", counts?.let(::averageTokens) ?: "—", Modifier.weight(1f))
                MetricDivider()
                AiMetric("今日", tokens(daily.lastOrNull()?.tokens ?: 0L), Modifier.weight(1f))
                MetricDivider()
                AiMetric("日均", tokens(dailyAverage(daily)), Modifier.weight(1f))
            }
        }
    }
    WindowDialog(show = showDetails, title = "AI 用量", onDismissRequest = { showDetails = false }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (counts == null) XTextRow(pending) else {
                fun number(value: Long?) = value?.let(::tokens) ?: "未上报"
                val items = listOf(
                        "总 Token" to number(counts.total),
                        "输入" to number(counts.input),
                        "输出" to number(counts.output),
                        "缓存命中" to number(counts.cached),
                        "推理" to number(counts.reasoning),
                        "聊天请求" to "${counts.requests} 次",
                        "自动回复" to "${counts.autoReplies} 次",
                        "已上报" to "${counts.reported} 次")
                AiUsageGrid(items)
                Text(buildString {
                    append("只记录接口实际返回的用量；缓存命中与推理分别包含在输入或输出里，不重复相加。")
                    if (counts.unreported > 0) append("其中 ${counts.unreported} 次请求接口未返回用量。")
                }, style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            XDialogSingleAction("完成", onClick = { showDetails = false })
        }
    }
}

/** 明细弹窗里的两列键值对，标签靠左、数值靠右，两端与弹窗内容边界对齐。 */
@Composable
private fun AiUsageGrid(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(2) { index ->
                    val item = row.getOrNull(index)
                    if (item == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(item.first, style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1,
                                    modifier = Modifier.weight(1f))
                            Text(item.second, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** 卡片里的一列指标，数值在上、名称在下；列间用细线分隔。 */
@Composable
private fun AiMetric(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(title, style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 指标之间的竖直细线。 */
@Composable
private fun MetricDivider() {
    Box(Modifier.width(1.dp).height(24.dp)
            .background(MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = .16f)))
}

/** 一行占比进度：左侧名称、中间条形、右侧数值。 */
@Composable
private fun AiUsageBar(title: String, value: Long?, share: Float, color: Color, modifier: Modifier = Modifier) {
    val track = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = .14f)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1,
                modifier = Modifier.width(32.dp))
        Canvas(Modifier.weight(1f).height(6.dp)) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(track, size = size, cornerRadius = radius)
            if (share > 0f) {
                val filled = (size.width * share).coerceIn(size.height, size.width)
                drawRoundRect(color, size = Size(filled, size.height), cornerRadius = radius)
            }
        }
        Text(value?.let(::tokens) ?: "—", style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
    }
}

/** 近七天 Token 柱形，按周一至周日排列，柱高为当天占峰值的比例，今天那一列用主色，无数据的日期留一道矮底。 */
@Composable
private fun AiUsageBars(days: List<AiUsageDay>, modifier: Modifier = Modifier) {
    val accent = MiuixTheme.colorScheme.primary
    val idle = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = .2f)
    val values = remember(days) { sevenDays(days).map { it?.tokens ?: 0L } }
    val today = remember(days) { todayColumn(days) }
    Canvas(modifier) {
        val maximum = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
        val slot = size.width / values.size
        val bar = minOf(slot * .42f, 14.dp.toPx())
        val floor = 3.dp.toPx()
        values.forEachIndexed { index, value ->
            val height = if (value <= 0L) floor
            else (size.height * (value.toFloat() / maximum)).coerceIn(floor, size.height)
            val color = if (index == today) accent else idle
            drawRoundRect(color, topLeft = Offset(slot * index + (slot - bar) / 2f, size.height - height),
                    size = Size(bar, height), cornerRadius = CornerRadius(bar / 2f))
        }
    }
}

/** 柱形图下方的一周单字，按周一至周日排列，今天那一格写作「今」并用主色。 */
@Composable
private fun AiUsageWeekdays(days: List<AiUsageDay>) {
    val today = remember(days) { todayColumn(days) }
    Row(Modifier.fillMaxWidth()) {
        repeat(WEEKDAYS.length) { index ->
            Text(if (index == today) "今" else WEEKDAYS[index].toString(),
                    style = MiuixTheme.textStyles.footnote2, maxLines = 1, textAlign = TextAlign.Center,
                    color = if (index == today) MiuixTheme.colorScheme.primary
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.weight(1f))
        }
    }
}

private const val WEEKDAYS = "一二三四五六日"

/** 最近七天的用量，按周一至周日排列；没有记录的日子为 null。 */
private fun sevenDays(days: List<AiUsageDay>): List<AiUsageDay?> {
    val today = days.lastOrNull()?.day ?: todayIndex()
    val column = todayColumn(days)
    val byDay = days.associateBy { it.day }
    return List(7) { index -> byDay[today - ((column - index + 7) % 7).toLong()] }
}

/** 今天在周一至周日七列中的下标。 */
private fun todayColumn(days: List<AiUsageDay>): Int {
    val today = days.lastOrNull()?.day ?: todayIndex()
    return LocalDate.ofEpochDay(today).dayOfWeek.value - 1
}

/** 今天在用量统计里的日序号，与存储算法一致。 */
private fun todayIndex(): Long {
    val now = System.currentTimeMillis()
    return (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L
}

/** 数值占总量的比例，缺值按 0 计。 */
private fun ratio(value: Long?, total: Long?): Float {
    val part = value ?: return 0f
    val all = total ?: return 0f
    if (all <= 0) return 0f
    return (part.toFloat() / all).coerceIn(0f, 1f)
}

/** 近七天平均每天的 Token。 */
private fun dailyAverage(days: List<AiUsageDay>): Long {
    if (days.isEmpty()) return 0L
    return days.sumOf { it.tokens } / days.size
}

/** 每次请求的平均 Token。 */
private fun averageTokens(totals: AiUsageTotals): String {
    val total = totals.total ?: return "—"
    if (totals.requests <= 0) return "—"
    return compactTokens(total / totals.requests)
}

/** 千分位整数。 */
private fun tokens(value: Long): String = String.format(Locale.US, "%,d", value)

/** 过长时压缩成 K/M/B，保留一位小数。 */
private fun compactTokens(value: Long): String = when {
    value < 10_000 -> tokens(value)
    value < 1_000_000 -> String.format(Locale.US, "%.1f K", value / 1_000.0)
    value < 1_000_000_000 -> String.format(Locale.US, "%.1f M", value / 1_000_000.0)
    else -> String.format(Locale.US, "%.1f B", value / 1_000_000_000.0)
}
