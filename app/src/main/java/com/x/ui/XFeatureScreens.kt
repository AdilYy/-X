package com.x.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.x.ui.components.*
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
internal fun FeaturesScreen(
        features: List<FeatureUi>, scrollBehavior: ScrollBehavior, title: String, contentBottomPadding: Dp,
        searching: Boolean, onSearchChange: (Boolean) -> Unit,
        onOpen: (FeatureUi) -> Unit, onToggle: (String, Boolean) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val items = remember(features) { featureTabItems(features) }
    val sections = remember(items) { items.groupBy { it.sectionTitle() } }
    val listState = rememberLazyListState()
    val searchList = rememberLazyListState()
    val words = query.trim()
    val search = remember(features, searching) { if (searching) FeatureSearch(features) else null }
    val hits = remember(search, words) {
        if (words.isBlank()) emptyList() else search?.find(words).orEmpty()
    }
    val keyboard = LocalSoftwareKeyboardController.current
    fun expand(active: Boolean) {
        if (!active) keyboard?.hide()
        onSearchChange(active)
    }
    LaunchedEffect(searching, words) {
        if (searching) searchList.requestScrollToItem(0) else query = ""
    }
    Scaffold(topBar = {
        Column {
            XTopBar(if (searching) "搜索功能" else title, scrollBehavior, actions = {
                if (searching) TextButton("取消", onClick = { expand(false) }, modifier = Modifier.padding(end = 12.dp))
                else IconButton(onClick = { expand(true) }, minWidth = 48.dp, minHeight = 48.dp) {
                    Icon(imageVector = XIcons.Search, contentDescription = "搜索功能",
                            tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                }
            })
            if (searching) {
                val focus = remember { FocusRequester() }
                Box(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surface)
                        .padding(horizontal = 12.dp, vertical = 6.dp).focusRequester(focus)) {
                    XSearchInput(query = query, onQueryChange = { query = it }, label = "功能名称或关键词",
                            expanded = true, onExpandedChange = ::expand, onSearch = { keyboard?.hide() })
                    LaunchedEffect(focus) { focus.requestFocus() }
                }
            }
        }
    }) { padding ->
        XPage(scrollBehavior, topInset = padding.calculateTopPadding(), contentBottomPadding = contentBottomPadding,
                listState = if (searching) searchList else listState) {
            if (searching) {
                if (words.isBlank()) group { XTextRow("搜索全部功能", "支持跨分类搜索") }
                else group(title = "搜索结果 · ${hits.size} 项", key = "feature_results") {
                    if (hits.isEmpty()) XTextRow("没有相关功能", "换个关键词试试")
                    hits.forEach { feature -> key(feature.id) { FeatureRow(feature, true, onOpen, onToggle) } }
                }
            } else {
                sections.forEach { (section, sectionItems) ->
                    val enabledCount = sectionItems.count { it.enabled }
                    group(title = "$section · 已开启 $enabledCount/${sectionItems.size}", key = section) {
                        sectionItems.forEach { feature ->
                            key(feature.id) { FeatureRow(feature, onOpen = onOpen, onToggle = onToggle) }
                        }
                    }
                }
            }
        }
    }
}
