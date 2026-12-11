package com.x.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.x.ui.components.XPage
import com.x.ui.components.group
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ChangelogScreen(
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        changelogEntries.forEach { entry ->
            group(key = "release:${entry.version}") {
                var expanded by rememberSaveable(entry.version) {
                    mutableStateOf(entry.version == changelogEntries.first().version)
                }
                ChangelogHeader(
                        entry = entry,
                        expanded = expanded,
                        onClick = { expanded = !expanded }
                )
                if (expanded) {
                    Column(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        entry.changes.forEach { item ->
                            Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                        text = item.title,
                                        style = MiuixTheme.textStyles.body1,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface
                                )
                                Text(
                                        text = item.summary,
                                        style = MiuixTheme.textStyles.body2,
                                        lineHeight = 1.5f.em,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangelogHeader(entry: ChangelogEntry, expanded: Boolean, onClick: () -> Unit) {
    val action = if (expanded) "收起" else "展开"
    BasicComponent(
            modifier = Modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" },
            onClick = onClick,
            onClickLabel = "$action v${entry.version} 更新日志",
            role = Role.Button,
            endActions = {
                Icon(
                        imageVector = if (expanded) XIcons.ExpandLess else XIcons.ExpandMore,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.size(20.dp)
                )
            }
    ) {
        Text(
                text = "v${entry.version} · ${entry.title}",
                style = MiuixTheme.textStyles.headline1,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
        )
        Text(
                text = entry.summary,
                modifier = Modifier.padding(top = 4.dp),
                style = MiuixTheme.textStyles.body2,
                lineHeight = 1.5f.em,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
        )
    }
}
