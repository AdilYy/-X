package com.x.ui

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
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** AI任务的横向进度、当前阶段与等待时长。 */
@Composable
internal fun AiProgressPanel(stage: String, description: String = "正在处理，请稍候。", progress: Float? = null) {
    val latest = rememberUpdatedState(progress)
    var displayed by remember { mutableFloatStateOf(0f) }
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var previous = start
        while (true) {
            val now = withFrameNanos { it }
            val frame = ((now - previous) / 1_000_000L).coerceIn(0L, 64L).toFloat()
            previous = now
            elapsed = ((now - start) / 1_000_000_000L).coerceAtLeast(0L)
            val target = (latest.value ?: continue).coerceIn(0f, 1f)
            val next = displayed + (target - displayed) * (1f - exp(-frame / SMOOTH_MS))
            displayed = maxOf(displayed, next).let { value ->
                if (target - value < CRAWL_GAP && value < CRAWL_CAP) {
                    (value + frame * CRAWL_RATE).coerceAtMost(CRAWL_CAP)
                } else value
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AiSupportingText(description)
            if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), height = 6.dp)
            else LinearProgressIndicator(progress = { displayed }, modifier = Modifier.fillMaxWidth(), height = 6.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stage, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f))
                Text(waiting(elapsed), style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

/** 进度显示值跟随目标的平滑时长。 */
private const val SMOOTH_MS = 240f

/** 目标停滞时的缓慢爬升：每毫秒增量、判定间距与上限。 */
private const val CRAWL_RATE = 0.000006f
private const val CRAWL_GAP = 0.01f
private const val CRAWL_CAP = 0.96f

private fun waiting(seconds: Long): String =
        if (seconds < 60) "已等待 ${seconds}s" else "已等待 ${seconds / 60}m ${seconds % 60}s"
