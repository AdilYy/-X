package com.x.host

import android.content.Intent
import com.x.core.XLog
import com.x.config.XConfig
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 应用创建前的热更新屏蔽。 */
object EarlyShield {

    private const val TAG = "X/EarlyShield"
    private const val TINKER_APPLICATION = "com.tencent.tinker.loader.app.TinkerApplication"
    private const val TINKER_LOADER = "com.tencent.tinker.loader.TinkerLoader"
    private const val SHARE_INTENT_UTIL = "com.tencent.tinker.loader.shareutil.ShareIntentUtil"
    private const val FLAG_KEY = "feature_disable_hot_update_enabled"

    @Volatile
    private var active = false

    /** 是否已安装早期屏蔽。 */
    fun installed(): Boolean = active

    /** 安装早期屏蔽钩子。 */
    fun install(hooks: HookManager, loader: ClassLoader, packageName: String): Int {
        if (!flagOnDisk(packageName)) return 0
        var count = 0
        val application = load(TINKER_APPLICATION, loader)
        val flags = method(application, "getTinkerFlags", 0)
        if (flags != null && hookFlags(hooks, flags)) count++
        val loaderClass = load(TINKER_LOADER, loader)
        val tryLoad = loaderClass?.declaredMethods?.firstOrNull {
            it.name == "tryLoadPatchFilesInternal" &&
                    it.parameterTypes.size >= 2 &&
                    it.parameterTypes[0].name == TINKER_APPLICATION &&
                    it.parameterTypes[1] == Intent::class.java
        }
        if (tryLoad != null && hookTryLoad(hooks, tryLoad, loader)) count++
        active = count > 0
        XLog.i(TAG, "早期热更新屏蔽：开关：开 钩子：$count")
        return count
    }

    private fun hookFlags(hooks: HookManager, method: Method): Boolean {
        val handle = hooks.hook(
                method,
                XposedInterface.Hooker { _ -> 0 },
                "x.early.tinker.flags"
        )
        return handle != null
    }

    private fun hookTryLoad(hooks: HookManager, method: Method, loader: ClassLoader): Boolean {
        val share = load(SHARE_INTENT_UTIL, loader)
        val setCode = share?.declaredMethods?.firstOrNull {
            it.name == "setIntentReturnCode" &&
                    Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.size == 2 &&
                    it.parameterTypes[0] == Intent::class.java
        }
        val handle = hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    val intent = chain.getArgs().firstOrNull { it is Intent } as? Intent
                    if (intent != null && setCode != null) {
                        try {
                            setCode.isAccessible = true
                            setCode.invoke(null, intent, -1)
                        } catch (_: Throwable) {
                        }
                    }
                    null
                },
                "x.early.tinker.tryload"
        )
        return handle != null
    }

    /** 读宿主配置原文。 */
    private fun flagOnDisk(packageName: String): Boolean {
        val xml = EarlyPrefs.read(packageName) ?: return false
        return EarlyPrefs.flag(xml, XConfig.KEY_ENABLED, XConfig.DEFAULT_ENABLED) && EarlyPrefs.flag(xml, FLAG_KEY)
    }

    private fun load(name: String, loader: ClassLoader): Class<*>? = try {
        Class.forName(name, false, loader)
    } catch (_: Throwable) {
        null
    }

    private fun method(clazz: Class<*>?, name: String, paramCount: Int): Method? {
        var current = clazz
        while (current != null) {
            val found = current.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.size == paramCount
            }
            if (found != null) {
                found.isAccessible = true
                return found
            }
            current = current.superclass
        }
        return null
    }
}
