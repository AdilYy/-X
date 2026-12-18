package com.x.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import com.x.diagnostics.HealthState
import com.x.ui.components.XTopBar
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold

/** Debug中的真实组件示例页面。 */
class UiPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initial = intent.getStringExtra("screen") ?: "features"
        if (initial == "finish") { finish(); return }
        val mode = if (intent.getBooleanExtra("dark", false)) ThemeMode.DARK else ThemeMode.LIGHT
        setContent {
            XTheme(mode) {
                var screen by remember { mutableStateOf(initial) }
                val scroll = MiuixScrollBehavior()
                val features = remember { previewFeatures() }
                if (initial in listOf("picker", "multiple")) {
                    var show by remember { mutableStateOf(true) }
                    val choices = remember { (1..25).map {
                        val group = initial == "multiple" && it % 2 == 0
                        XChoiceOverlay.Choice(if (group) "example_$it@chatroom" else "wxid_example_$it",
                                if (initial == "picker") "示例项 $it" else if (group) "示例群聊 $it" else "示例好友 $it",
                                group = if (initial == "picker") "" else if (group) "群聊" else "好友")
                    } }
                    XSelectionDialog(show, if (initial == "picker") "选择对象" else "回复对象", choices, setOf("wxid_example_2"),
                            multiple = initial == "multiple", onSelect = {}, onDismiss = { show = false }, onDismissFinished = { finish() })
                }
                Scaffold(topBar = { XTopBar(screen, scroll) }) { padding ->
                    when (screen) {
                        else -> FeaturesScreen(features, scroll, "功能", padding.calculateBottomPadding(),
                                false, { _ -> }, onOpen = {}, onToggle = { _, _ -> })
                    }
                }
            }
        }
    }
}

private fun previewFeatures(): List<FeatureUi> {
    val rows = listOf(
            Triple("anti_revoke", "消息防撤回", FeatureGroup.CHAT),
            Triple("message_time", "消息时间", FeatureGroup.CHAT),
            Triple("voice_forward", "语音转发", FeatureGroup.CHAT),
            Triple("sns_detail", "底部详情", FeatureGroup.MOMENTS),
            Triple("ads", "朋友圈广告", FeatureGroup.ADS),
            Triple("tools", "实用工具", FeatureGroup.OTHER)
    )
    return rows.map { (id, title, group) -> FeatureUi(id, title, "设置功能与使用方式", true, true, "已开启", HealthState.READY,
            emptyList(), group = group, kind = FeatureKind.GENERIC) }
}
