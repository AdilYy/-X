package com.x.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 等宽标签组，支持拖动预览和松手选择。 */
@Composable
internal fun XTabs(
        tabs: List<String>,
        selected: Int,
        onSelected: (Int) -> Unit,
        modifier: Modifier = Modifier,
        horizontalPadding: Dp = 12.dp
) {
    if (tabs.isEmpty()) return
    val count = tabs.size
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val contourPx = with(density) { SEGMENT_CONTOUR.toPx() }
    val spacingPx = with(density) { SEGMENT_SPACING.toPx() }
    val currentOnSelected by rememberUpdatedState(onSelected)
    var dragIndex by remember(count, density, rtl) { mutableIntStateOf(-1) }
    val shown = if (dragIndex in tabs.indices) dragIndex else selected.coerceIn(tabs.indices)
    TabRowWithContour(tabs = tabs, selectedTabIndex = shown,
            onTabSelected = onSelected,
            modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .pointerInput(count, contourPx, spacingPx, rtl) {
                        fun tabAt(x: Float): Int {
                            val step = (size.width - 2 * contourPx + spacingPx) / count
                            if (step <= 0f) return 0
                            val offset = if (rtl) size.width - x else x
                            return ((offset - contourPx + spacingPx / 2) / step).toInt().coerceIn(0, count - 1)
                        }
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                    requireUnconsumed = false, pass = PointerEventPass.Initial)
                            var dragging = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (dragging && !change.isConsumed) {
                                        currentOnSelected(tabAt(change.position.x))
                                        change.consume()
                                    }
                                    break
                                }
                                if (change.isConsumed) break
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (!dragging) {
                                    if (abs(dy) > slop && abs(dy) > abs(dx)) break
                                    if (abs(dx) > slop) dragging = true
                                }
                                if (dragging) {
                                    dragIndex = tabAt(change.position.x)
                                    change.consume()
                                }
                            }
                            dragIndex = -1
                        }
                    },
            colors = TabRowDefaults.tabRowColors(
                    backgroundColor = CardDefaults.defaultColors().color,
                    selectedBackgroundColor = MiuixTheme.colorScheme.surfaceContainerHighest),
            cornerRadius = SEGMENT_CORNER_RADIUS,
            minWidth = 0.dp,
            itemSpacing = SEGMENT_SPACING)
}

private val SEGMENT_CONTOUR = 5.dp
private val SEGMENT_SPACING = 4.dp
private val SEGMENT_CORNER_RADIUS = 16.dp
