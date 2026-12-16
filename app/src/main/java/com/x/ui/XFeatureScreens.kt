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
    val groups = remember(features) { featureTabItems(features).groupBy { it.group } }
    val categories = remember(groups) { FeatureGroup.entries.filter { it in groups && it != FeatureGroup.AI } }
    val selected = categories.firstOrNull { it.name == category } ?: categories.firstOrNull()
    val listState = rememberLazyListState()
    val searchList = rememberLazyListState()
    val words = query.trim()
    val search = remember(features) { FeatureSearch(features) }
    val hits = remember(search, words) {
        if (words.isBlank()) emptyList() else search.find(words)
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val tabLabels = remember(categories) { categories.map { it.title } }
    fun expand(active: Boolean) {
        if (!active) {
            keyboard?.hide()
            query = ""
        }
        searching = active
    }
    fun selectPage(index: Int) {
        val next = categories.getOrNull(index) ?: return
        if (next.name == category) return
        category = next.name
        listState.requestScrollToItem(0)
    }
    LaunchedEffect(searching, words) { if (searching) searchList.requestScrollToItem(0) }
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding,
            listState = if (searching) searchList else listState) {
        item(key = "features_header") {
            SearchBar(expanded = searching, onExpandedChange = ::expand,
                    outsideEndAction = { TextButton("取消", onClick = { expand(false) }, modifier = Modifier.padding(end = 12.dp)) },
                    inputField = {
                        XSearchInput(query = query, onQueryChange = { query = it }, label = "搜索功能",
                                expanded = searching, onExpandedChange = ::expand, onSearch = { keyboard?.hide() })
                    }) {}
            if (!searching && categories.size > 1) XTabs(tabLabels, categories.indexOf(selected),
                    onSelected = ::selectPage, modifier = Modifier.padding(top = 12.dp))
        }
        if (searching) {
            if (words.isBlank()) group { XTextRow("搜索全部功能", "输入功能名或关键词") }
            else group(title = "搜索结果 · ${hits.size} 项", key = "feature_results") {
                if (hits.isEmpty()) XTextRow("没有相关功能", "换个关键词试试")
                hits.forEach { feature -> key(feature.id) { FeatureRow(feature, true, onOpen, onToggle) } }
            }
        } else {
            val shown = listOfNotNull(selected)
            shown.forEach { item ->
                val items = groups[item].orEmpty()
                val enabled = items.count { it.enabled }
                group(title = "${item.title} · 已开启 $enabled/${items.size}", key = item.name) {
                    items.forEach { feature ->
                        key(feature.id) { FeatureRow(feature, onOpen = onOpen, onToggle = onToggle) }
                    }
                }
            }
        }
    }
}
