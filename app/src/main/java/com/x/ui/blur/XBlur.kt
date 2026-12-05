package com.x.ui.blur

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 顶栏与底栏模糊的总开关。 */
val LocalEnableBlur = staticCompositionLocalOf { false }

/** 页面级模糊背板：顶栏读、同页列表写。 */
val LocalPageBlurBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/** 建立受模糊开关和设备能力控制的采样源。 */
@Composable
fun rememberBlurBackdrop(enableBlur: Boolean): LayerBackdrop? {
    if (!enableBlur || !isRuntimeShaderSupported()) return null
    val surfaceColor = MiuixTheme.colorScheme.surface
    return rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
}

/** 给一个页面配一份模糊背板并下发给 [LocalPageBlurBackdrop]。 */
@Composable
fun XPageBlurScope(content: @Composable () -> Unit) {
    val backdrop = rememberBlurBackdrop(LocalEnableBlur.current)
    if (backdrop == null) {
        content()
    } else {
        CompositionLocalProvider(LocalPageBlurBackdrop provides backdrop) { content() }
    }
}

/** 顶栏渐变模糊与普通底栏均匀模糊背景。 */
@Composable
fun BlurredBar(
    backdrop: LayerBackdrop?,
    gradient: ProgressiveBlur? = null,
    content: @Composable () -> Unit,
) {
    val colors = BlurColors(
        blendColors = listOf(
            BlendColorEntry(color = MiuixTheme.colorScheme.surface.copy(alpha = 0.8f)),
        ),
    )
    Box(
        modifier = when {
            backdrop == null -> Modifier
            gradient == null -> Modifier.textureBlur(
                backdrop = backdrop,
                shape = RectangleShape,
                blurRadius = 25f,
                colors = colors,
            )
            else -> Modifier.progressiveTextureBlur(
                backdrop = backdrop,
                shape = RectangleShape,
                blurRadius = 25f,
                gradient = gradient,
                colors = colors,
            )
        },
    ) {
        content()
    }
}
