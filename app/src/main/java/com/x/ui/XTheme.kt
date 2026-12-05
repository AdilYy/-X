package com.x.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

private const val TAG = "X-StatusBar"

private const val RESTORE_CHECK_DELAY_MS = 150L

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
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    SystemBarAppearance(dark)
    MiuixTheme(controller = controller, content = content)
}

@Composable
private fun SystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    DisposableEffect(view, dark) {
        val window = view.context.findActivity()?.window
        if (window == null) return@DisposableEffect onDispose { }
        val controller = WindowCompat.getInsetsController(window, view)
        SystemBarLease.enter(controller.isAppearanceLightStatusBars)
        Log.i(
                TAG,
                "覆盖层设置系统栏：dark=$dark，宿主初始 status=${SystemBarLease.hostStatusWhenOpened}"
        )
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        onDispose {
            SystemBarLease.exit(view, controller)
        }
    }
}

private object SystemBarLease {

    private var layers = 0

    var hostStatusWhenOpened: Boolean = true
        private set

    private var pending: Runnable? = null

    fun enter(hostStatus: Boolean) {
        val continuing = pending != null
        cancelPending()
        if (layers == 0 && !continuing) {
            hostStatusWhenOpened = hostStatus
        }
        layers++
    }

    fun exit(view: View, controller: WindowInsetsControllerCompat) {
        layers = (layers - 1).coerceAtLeast(0)
        if (layers > 0) {
            return
        }
        val hostDark = view.context.isHostNightMode()
        val task = Runnable {
            pending = null
            if (layers > 0) {
                Log.i(TAG, "覆盖层重新出现，跳过系统栏还原")
                return@Runnable
            }
            val actual = controller.isAppearanceLightStatusBars
            if (actual == !hostDark) {
                Log.i(TAG, "宿主已自行还原系统栏 status=$actual，不处理")
                return@Runnable
            }
            controller.isAppearanceLightStatusBars = !hostDark
            controller.isAppearanceLightNavigationBars = !hostDark
            Log.i(TAG, "系统栏还原：hostDark=$hostDark，覆盖前 status=$actual")
        }
        pending = task
        Handler(Looper.getMainLooper()).postDelayed(task, RESTORE_CHECK_DELAY_MS)
    }

    private fun cancelPending() {
        pending?.let { Handler(Looper.getMainLooper()).removeCallbacks(it) }
        pending = null
    }
}

private fun Context.isHostNightMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

private fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}


