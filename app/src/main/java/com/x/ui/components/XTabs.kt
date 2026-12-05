package com.x.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分段标签：不铺轨道底色，选中项用实心胶囊标出，超宽时横向滚动。
 *
 * 胶囊取 surfaceContainerHighest，页面底 surface 与卡片、弹窗底 surfaceContainer
 * 上都是同一个不透明色值，三处一致且都比所在容器亮一档。
 */
@Composable
internal fun XTabs(
        tabs: List<String>,
        selected: Int,
        onSelected: (Int) -> Unit,
        modifier: Modifier = Modifier,
        horizontalPadding: Dp = 12.dp
) {
    if (tabs.isEmpty()) return
    TabRow(tabs = tabs, selectedTabIndex = selected.coerceIn(tabs.indices), onTabSelected = onSelected,
            modifier = modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
            colors = TabRowDefaults.tabRowColors(
                    backgroundColor = Color.Transparent,
                    selectedBackgroundColor = MiuixTheme.colorScheme.surfaceContainerHighest))
}
