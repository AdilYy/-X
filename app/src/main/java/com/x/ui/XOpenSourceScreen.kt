package com.x.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.x.core.XToast
import com.x.ui.components.XPage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

private data class OpenSourceProject(
        val category: String,
        val name: String,
        val license: String,
        val maintainer: String,
        val description: String,
        val repository: String
)

private val openSourceProjects = listOf(
        OpenSourceProject(
                "界面",
                "Miuix",
                "Apache-2.0",
                "compose-miuix-ui",
                "Compose 设置界面组件与导航。",
                "https://github.com/compose-miuix-ui/miuix"
        ),
        OpenSourceProject(
                "界面",
                "AndroidX / Jetpack Compose",
                "Apache-2.0",
                "Google",
                "Android 与 Compose 基础组件。",
                "https://github.com/androidx/androidx"
        ),
        OpenSourceProject(
                "界面",
                "XMillet 图标",
                "GPL-3.0",
                "XMillet / univers629",
                "主页 Xposed API 标识的矢量来源。",
                "https://github.com/univers629/XMillet"
        ),
        OpenSourceProject(
                "基础库",
                "kotlinx.serialization",
                "Apache-2.0",
                "Kotlin Foundation",
                "配置数据序列化组件。",
                "https://github.com/Kotlin/kotlinx.serialization"
        ),
        OpenSourceProject(
                "基础库",
                "libxposed API / Service",
                "Apache-2.0",
                "libxposed",
                "Xposed 模块接口与跨进程服务。",
                "https://github.com/libxposed"
        ),
        OpenSourceProject(
                "工具类",
                "DexKit",
                "Apache-2.0",
                "LuckyPray",
                "运行时 DEX 查询与目标定位。",
                "https://github.com/LuckyPray/DexKit"
        ),
        OpenSourceProject(
                "工具类",
                "DexSQL",
                "DexSQL Binary License 1.0 / MIT",
                "LSPosed",
                "PC 端 DEX 分析与版本核验工具。",
                "https://github.com/LSPosed/dexsql-release"
        )
)

@Composable
internal fun OpenSourceLicensesScreen(
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        openSourceProjects.groupBy { it.category }.forEach { (category, projects) ->
            // 标题与首张卡片同属一项，避免列表间距把标题和卡片拉开。
            item(key = "category:$category") {
                Column {
                    SmallTitle(text = category)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        projects.forEach { project -> OpenSourceProjectCard(project, context) }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenSourceProjectCard(project: OpenSourceProject, context: Context) {
    val colors = MiuixTheme.colorScheme
    Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            onClick = { openRepository(context, project.repository) },
            pressFeedbackType = PressFeedbackType.Sink
    ) {
        Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                        text = project.name,
                        style = MiuixTheme.textStyles.title4,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f)
                )
                Text(
                        text = project.license,
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary
                )
            }
            Text(
                    text = "维护者：${project.maintainer}",
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary
            )
            Text(
                    text = project.description,
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary
            )
            Text(
                    text = project.repository,
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.primary
            )
        }
    }
}

internal fun openRepository(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { XToast.show(context, "无法打开项目仓库") }
}
