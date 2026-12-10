package com.x.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 进度显示值的平滑推进：追平目标值，等待期间只允许略超目标，不虚构接近完成的位置。 */
internal class ProgressMotion {
    private var fraction = 0f

    fun advance(target: Float, elapsedMs: Long): Float {
        val elapsed = elapsedMs.coerceIn(0L, 64L).toFloat()
        val value = target.coerceIn(0f, 1f)
        val ceiling = if (value >= 0.995f) 1f else (value + OVERRUN).coerceAtMost(0.995f)
        val eased = fraction + (value - fraction) * (1f - exp(-elapsed / SMOOTH_MS))
        val catching = minOf(eased, fraction + elapsed * CATCH_RATE)
        val crawling = fraction + elapsed * CRAWL_RATE
        fraction = maxOf(catching, crawling).coerceAtMost(ceiling).coerceAtLeast(fraction)
        return fraction
    }

    private companion object {
        const val SMOOTH_MS = 600f
        const val CATCH_RATE = 0.00006f
        const val CRAWL_RATE = 0.00001f
        const val OVERRUN = 0.03f
    }
}

/** 逐帧推进的显示进度；smooth=false 时直接使用调用方已经平滑过的值。 */
@Composable
internal fun rememberProgress(progress: Float?, smooth: Boolean = true): Float {
    var displayed by remember { mutableFloatStateOf(0f) }
    val latest = rememberUpdatedState(progress)
    LaunchedEffect(smooth) {
        if (!smooth) return@LaunchedEffect
        val motion = ProgressMotion()
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            latest.value?.let { displayed = motion.advance(it, (now - previous) / 1_000_000L) }
            previous = now
        }
    }
    return if (smooth) displayed else (progress ?: 0f).coerceIn(0f, 1f)
}

/** 当前任务已等待的秒数。 */
@Composable
internal fun rememberElapsed(): Long {
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            elapsed = ((now - start) / 1_000_000_000L).coerceAtLeast(0L)
        }
    }
    return elapsed
}

/** 进度条：progress 为 null 时显示不确定进度。 */
@Composable
internal fun XProgressBar(progress: Float?, modifier: Modifier = Modifier, smooth: Boolean = true, height: Dp = 6.dp) {
    if (progress == null) {
        LinearProgressIndicator(modifier = modifier.fillMaxWidth(), height = height)
    } else {
        val displayed = rememberProgress(progress, smooth)
        LinearProgressIndicator(progress = { displayed }, modifier = modifier.fillMaxWidth(), height = height)
    }
}

/** 任务进度卡片：说明行、进度条、当前阶段，以及百分比或等待时长。 */
@Composable
internal fun XProgressCard(stage: String, description: String = "正在处理，请稍候。", progress: Float? = null,
                           smooth: Boolean = true, detail: String = "", modifier: Modifier = Modifier) {
    val displayed = rememberProgress(progress, smooth)
    val elapsed = rememberElapsed()
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (description.isNotBlank()) {
                Text(description, modifier = Modifier.fillMaxWidth(), style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), height = 6.dp)
            else LinearProgressIndicator(progress = { displayed }, modifier = Modifier.fillMaxWidth(), height = 6.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stage, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f))
                Text(if (progress == null) waiting(elapsed) else "${(displayed * 100).toInt()}% · ${waiting(elapsed)}",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (detail.isNotBlank()) {
                Text(detail, modifier = Modifier.fillMaxWidth(), style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun waiting(seconds: Long): String =
        if (seconds < 60) "已等待 ${seconds}s" else "已等待 ${seconds / 60}m ${seconds % 60}s"
