package com.x.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.x.ui.components.*
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
internal fun FeaturesScreen(
        features: List<FeatureUi>, scrollBehavior: ScrollBehavior, topInset: Dp, contentBottomPadding: Dp,
        onOpen: (FeatureUi) -> Unit, onToggle: (String, Boolean) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf("") }
    val pageFeatures = remember(features) { featureTabItems(features) }
    val groups = remember(pageFeatures) { pageFeatures.groupBy { it.group } }
    val categories = FeatureGroup.entries.filter { it != FeatureGroup.AI && groups[it].orEmpty().isNotEmpty() }
    val selected = categories.firstOrNull { it.name == category }
    val listStates = (0..FeatureGroup.entries.size).map { rememberLazyListState() }
    val searchList = rememberLazyListState()
    val words = query.trim()
    val hits = remember(pageFeatures, words) { pageFeatures.filter { it.matchesSearch(words) } }
    val keyboard = LocalSoftwareKeyboardController.current
    val tabLabels = listOf("全部") + categories.map { it.title }
    fun leaveSearch() { keyboard?.hide(); searching = false; query = "" }
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding,
            listState = if (searching) searchList else listStates[(selected?.ordinal ?: -1) + 1],
            header = {
                SearchBar(expanded = searching, onExpandedChange = { if (it) searching = true else leaveSearch() },
                        outsideEndAction = { TextButton("取消", onClick = ::leaveSearch, modifier = Modifier.padding(end = 12.dp)) },
                        inputField = {
                            XSearchInput(query = query, onQueryChange = { query = it }, label = "搜索功能",
                                    expanded = searching, onExpandedChange = { searching = it }, onSearch = { keyboard?.hide() })
                        }) {}
                if (!searching) XTabs(tabLabels, categories.indexOf(selected) + 1,
                        onSelected = { category = categories.getOrNull(it - 1)?.name.orEmpty() },
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
            }) {
        if (searching) {
            if (words.isBlank()) group { XTextRow("搜索全部功能", "输入功能名或关键词") }
            else {
                group(title = "搜索结果 · ${hits.size} 项") {
                    if (hits.isEmpty()) XTextRow("没有相关功能", "换个关键词试试")
                    hits.forEach { feature -> key(feature.id) { FeatureRow(feature, true, onOpen, onToggle) } }
                }
            }
        } else categories.filter { selected == null || it == selected }.forEach { section ->
            val items = groups[section].orEmpty()
            val enabled = items.count { it.enabled && (it.switchEnabled || it.locked) }
            val title = "${section.title} · 已开启 $enabled/${items.size}"
            group(title = title, key = section.name) {
                items.forEach { feature -> key(feature.id) { FeatureRow(feature, onOpen = onOpen, onToggle = onToggle) } }
            }
        }
    }
}
