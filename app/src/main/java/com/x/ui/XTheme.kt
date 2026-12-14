package com.x.ui

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

enum class ThemeMode(val storageValue: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun from(value: String?): ThemeMode =
                entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

@Composable
fun XTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val controller = remember(mode) {
        ThemeController(
                colorSchemeMode = when (mode) {
                    ThemeMode.SYSTEM -> ColorSchemeMode.System
                    ThemeMode.LIGHT -> ColorSchemeMode.Light
                    ThemeMode.DARK -> ColorSchemeMode.Dark
                }
        )
    }
    MiuixTheme(controller = controller) {
        SystemBarAppearance(MiuixTheme.colorScheme.surface.luminance() < 0.5f)
        content()
    }
}

@Composable
@Suppress("DEPRECATION")
private fun SystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val decor = view.rootView
    val token = remember(decor) { Any() }
    DisposableEffect(decor) {
        val lease = systemBars.getOrPut(decor) { SystemBarLease(decor.systemUiVisibility) }
        onDispose { if (lease.exit(decor, token)) systemBars.remove(decor) }
    }
    SideEffect {
        systemBars[decor]?.update(decor, token, !dark)
    }
}

private val systemBars = WeakHashMap<View, SystemBarLease>()

/** 沿用宿主 DecorView 的系统栏明暗标记，按窗口和覆盖层顺序还原。 */
@Suppress("DEPRECATION")
private class SystemBarLease(private val hostFlags: Int) {
    private val layers = linkedMapOf<Any, Int>()

    fun update(decor: View, token: Any, light: Boolean) {
        val flags = if (light) LIGHT_BARS else 0
        if (layers.put(token, flags) == flags || layers.keys.last() !== token) return
        decor.systemUiVisibility = (decor.systemUiVisibility and LIGHT_BARS.inv()) or flags
    }

    fun exit(decor: View, token: Any): Boolean {
        val top = layers.keys.lastOrNull() === token
        val applied = layers.remove(token) ?: return layers.isEmpty()
        if (!top) return false
        val current = decor.systemUiVisibility
        // 只还原仍由该层控制的栏，保留宿主期间对另一栏和布局的修改。
        val mask = LIGHT_BARS and (current xor applied).inv()
        val previous = layers.values.lastOrNull() ?: hostFlags
        decor.systemUiVisibility = (current and mask.inv()) or (previous and mask)
        return layers.isEmpty()
    }

    private companion object {
        const val LIGHT_BARS = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }
}


