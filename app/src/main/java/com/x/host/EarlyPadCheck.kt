package com.x.host

import com.x.core.MethodDescriptor
import com.x.core.XLog
import com.x.config.ConfigSource
import com.x.config.XConfig
import android.content.SharedPreferences
import com.x.diagnostics.XDiagnostics
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import java.lang.reflect.Method

/** 平板判定的早期钩子：应用创建前按上次缓存的描述符接管判定。 */
object EarlyPadCheck {

    private const val TAG = "X/Tablet"
    private const val KEY_DESCRIPTOR = "tablet_pad_method"
    private const val KEY_ENTRIES = "tablet_pad_entries"
    private const val KEY_ENABLED = "feature_tablet_mode_enabled"
    private const val TINKER_APPLICATION = "com.tencent.tinker.loader.app.TinkerApplication"

    private val CALLS = AtomicInteger()

    @Volatile
    private var runtimeConfig: ConfigSource? = null
    @Volatile
    private var diagnostics: SharedPreferences? = null
    private val installedMethods = ConcurrentHashMap.newKeySet<Method>()

    fun bind(config: ConfigSource, diagnostics: SharedPreferences?) {
        runtimeConfig = config
        this.diagnostics = diagnostics
    }

    fun owns(method: Method): Boolean = method in installedMethods

    /** 开关打开且已有方法缓存时，在 Application 创建之前接管平板判定。 */
    fun install(hooks: HookManager, loader: ClassLoader, packageName: String,
                scope: (ClassLoader) -> String?): Boolean {
        if (installAfterTinker(hooks, loader, packageName, scope)) return true
        return installNow(hooks, loader, packageName, scope)
    }

    /** 在 Tinker 换 ClassLoader 之后再装一次，否则钩到的是没被运行的那份类。 */
    private fun installAfterTinker(
            hooks: HookManager,
            loader: ClassLoader,
            packageName: String,
            scope: (ClassLoader) -> String?
    ): Boolean {
        val clazz = try {
            Class.forName(TINKER_APPLICATION, false, loader)
        } catch (t: Throwable) {
            XLog.w(TAG, "Tinker 回调不可用，退回应用创建前时机：${t.message}")
            return false
        }
        var hooked = false
        for (method in clazz.declaredMethods) {
            if (method.name != "onBaseContextAttached") continue
            method.isAccessible = true
            val handle = hooks.hook(
                    method,
                    XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val runtime = chain.thisObject?.javaClass?.classLoader ?: loader
                        if (runtime !== loader) {
                            XLog.i(TAG, "运行时 ClassLoader 与早期不同，改用运行时 ClassLoader 装钩子")
                        }
                        installNow(hooks, runtime, packageName, scope)
                        result
                    },
                    "x.tablet.early.tinker"
            )
            if (handle != null) hooked = true
        }
        if (hooked) XLog.i(TAG, "平板早期通道已挂在 Tinker 回调上")
        return hooked
    }

    private fun installNow(
            hooks: HookManager,
            loader: ClassLoader,
            packageName: String,
            scope: (ClassLoader) -> String?
    ): Boolean {
        val xml = EarlyPrefs.read(packageName) ?: return false
        if (!EarlyPrefs.flag(xml, XConfig.KEY_ENABLED, XConfig.DEFAULT_ENABLED)) return false
        if (!EarlyPrefs.flag(xml, KEY_ENABLED)) return false
        val expected = scope(loader) ?: return false
        if (EarlyPrefs.string(xml, EarlyPadScope.KEY) != expected) {
            XLog.i(TAG, "平板早期钩子跳过：缓存环境已变化，等待正常解析")
            return false
        }
        val descriptor = EarlyPrefs.string(xml, KEY_DESCRIPTOR)
        val entries = EarlyPrefs.string(xml, KEY_ENTRIES)
        if (descriptor.isNullOrEmpty() && entries.isNullOrEmpty()) {
            XLog.i(TAG, "平板早期钩子跳过：尚无方法缓存，本次启动后写入，重启宿主生效")
            return false
        }
        var hooked = false
        if (!descriptor.isNullOrEmpty()) hooked = hookDescriptor(hooks, loader, descriptor) || hooked
        if (!entries.isNullOrEmpty()) {
            for (item in entries.split("|")) {
                hooked = hookDescriptor(hooks, loader, item) || hooked
            }
        }
        return hooked
    }

    private fun hookDescriptor(hooks: HookManager, loader: ClassLoader, descriptor: String): Boolean {
        if (descriptor.isEmpty()) return false
        val method = MethodDescriptor.resolve(descriptor, loader)
        if (method == null) {
            XLog.w(TAG, "平板早期钩子跳过：描述符解析失败 $descriptor")
            return false
        }
        if (method.returnType != java.lang.Boolean.TYPE &&
                method.returnType != Boolean::class.javaObjectType) return false
        if (owns(method)) return true
        val handle = hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    val config = runtimeConfig
                    if (config != null && (!config.getBoolean(XConfig.KEY_ENABLED, XConfig.DEFAULT_ENABLED) ||
                                    !config.getBoolean(KEY_ENABLED, false))) return@Hooker chain.proceed()
                    val count = CALLS.incrementAndGet()
                    XDiagnostics.hit(diagnostics, "tablet_mode")
                    if (count <= 5) XLog.i(TAG, "平板判定（早期）被调用（第 $count 次）")
                    !CallUiDetector.inCallUi()
                },
                "x.tablet.early." + method.name
        )
        if (handle == null) {
            XLog.w(TAG, "平板早期钩子失败：${method.toGenericString()}")
            return false
        }
        installedMethods.add(method)
        XLog.i(TAG, "平板判定已早期接管：${method.toGenericString()}")
        return true
    }
}
