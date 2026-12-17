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
    private const val RFIX_ENGINE = "com.tencent.rfix.loader.engine.PatchLoadEngineBase"
    private const val RFIX_RESULT = "com.tencent.rfix.loader.entity.RFixLoadResult"
    private const val RFIX_TINKER = "Tinker"

    @Volatile
    private var active = false

    @Volatile
    private var rfixCount = 0

    /** 已安装的 QQ RFix 早期钩子数量。 */
    fun rfixHooks(): Int = rfixCount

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

    /**
     * QQ 的 RFix 热补丁屏蔽：在 `PatchLoadEngineBase#checkProcessEnable(RFixLoadResult)` 拦截，
     * 只拦 Tinker，QFix 与 Redirect 照常加载。
     */
    fun installRfix(hooks: HookManager, loader: ClassLoader, packageName: String): Int {
        rfixCount = 0
        if (!rfixFlagOnDisk(packageName)) return 0
        val engine = load(RFIX_ENGINE, loader) ?: run {
            XLog.w(TAG, "未找到 $RFIX_ENGINE，QQ 热补丁屏蔽不可用")
            return 0
        }
        val result = load(RFIX_RESULT, loader) ?: run {
            XLog.w(TAG, "未找到 $RFIX_RESULT，QQ 热补丁屏蔽不可用")
            return 0
        }
        val target = engine.declaredMethods.firstOrNull { method ->
            method.name == "checkProcessEnable" &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == result &&
                    method.returnType == java.lang.Boolean.TYPE &&
                    !Modifier.isStatic(method.modifiers) &&
                    !Modifier.isAbstract(method.modifiers)
        }
        if (target == null) {
            XLog.w(TAG, "未找到 checkProcessEnable(RFixLoadResult)，QQ 热补丁屏蔽不可用")
            return 0
        }
        target.isAccessible = true
        val handle = hooks.hook(
                target,
                XposedInterface.Hooker { chain ->
                    if (rfixBlocked(packageName, chain.getArgs().firstOrNull())) false else chain.proceed()
                },
                "x.early.qq.rfix"
        ) ?: return 0
        rfixCount = 1
        XLog.i(TAG, "QQ 热补丁屏蔽已接管：${engine.name}#${target.name}")
        return 1
    }

    /** 配置已开，且这次加载的是 Tinker 类型的补丁。 */
    private fun rfixBlocked(packageName: String, result: Any?): Boolean {
        if (result == null || !rfixFlagOnDisk(packageName)) return false
        val info = readField(result, "patchInfo") ?: return false
        val type = readField(info, "patchType") as? String ?: return false
        if (type != RFIX_TINKER) return false
        XLog.i(TAG, "已拦截 QQ 热补丁加载：patchType=$type")
        return true
    }

    /** 沿父类链读取第一个命名字段的实例值。 */
    private fun readField(holder: Any, name: String): Any? {
        var type: Class<*>? = holder.javaClass
        while (type != null) {
            val field = try {
                type.getDeclaredField(name)
            } catch (_: Throwable) {
                null
            }
            if (field != null) {
                return try {
                    field.isAccessible = true
                    field.get(holder)
                } catch (_: Throwable) {
                    null
                }
            }
            type = type.superclass
        }
        return null
    }

    /** QQ 热补丁开关：读宿主落盘配置，早期阶段还没有 Context。 */
    private fun rfixFlagOnDisk(packageName: String): Boolean {
        val xml = EarlyPrefs.read(packageName) ?: return false
        return EarlyPrefs.flag(xml, XConfig.KEY_ENABLED, XConfig.DEFAULT_ENABLED) &&
                EarlyPrefs.flag(xml, XConfig.KEY_QQ_DISABLE_HOT_PATCH, XConfig.DEFAULT_QQ_DISABLE_HOT_PATCH)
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
