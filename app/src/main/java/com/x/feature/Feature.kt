package com.x.feature

import android.content.Context
import android.content.SharedPreferences
import com.x.adapt.TargetFallback
import com.x.config.ConfigSource
import com.x.data.XDataStore
import com.x.hook.HookManager
import java.lang.reflect.Method

/** 功能安装结果的显式意图。 */
internal enum class InstallationIntent {
    NONE,
    PURE,
    DEFERRED
}

/** 功能安装过程中的结果标记。 */
class InstallationSignal internal constructor() {
    internal var intent: InstallationIntent = InstallationIntent.NONE
    internal var reason: String = ""
    internal var resolved: ((String) -> Unit)? = null
}

/** 功能安装入口。 */
interface Feature {
    /** 功能元数据。 */
    val spec: FeatureSpec

    /** 安装钩子。 */
    fun install(context: FeatureContext)

    /** 开关切换后回调，在主线程执行。 */
    fun onConfigChanged(featureId: String, enabled: Boolean) {}

    /** 外观配置改动后回调，在主线程执行。 */
    fun onAppearanceChanged(featureId: String) {}
}

/** 功能安装上下文。 */
class FeatureContext(
        /** 钩子管理。 */
        val hooks: HookManager,
        /** 配置来源。 */
        val config: ConfigSource,
        /** 已解析的目标：方法、字段、类或构造器。 */
        val targets: Map<String, List<Any>>,
        /** 宿主类加载器。 */
        val loader: ClassLoader,
        /** 诊断记录。 */
        val diagnostics: SharedPreferences? = null,
        /** 宿主包名。 */
        val hostPackage: String = "",
        /** 当前进程名。 */
        val processName: String = "",
        /** 宿主版本。 */
        val hostVersion: String = "",
        /** 框架信息。 */
        val framework: String = "",
        /** 模块 APK 路径。 */
        val moduleApk: String? = null,
        /** 宿主配置文件，供功能写入下次启动要用的缓存。 */
        val preferences: SharedPreferences? = null,
        /** 宿主 Application，供功能访问宿主私有目录。 */
        val appContext: Context? = null,
        /** 主解析未命中的目标可再解析一次。 */
        private val fallback: TargetFallback? = null,
        private val installationSignal: InstallationSignal = InstallationSignal(),
        private val retried: MutableMap<String, List<Any>> = LinkedHashMap()
) {

    internal fun withTargets(updated: Map<String, List<Any>>): FeatureContext = FeatureContext(
            hooks, config, updated, loader, diagnostics, hostPackage, processName,
            hostVersion, framework, moduleApk, preferences, appContext
    )

    fun withHooks(manager: HookManager): FeatureContext = FeatureContext(
            manager, config, targets, loader, diagnostics, hostPackage, processName,
            hostVersion, framework, moduleApk, preferences, appContext, fallback, installationSignal, retried
    )

    /** 标记没有宿主钩子的纯注册功能。 */
    fun markPureRegistration() {
        installationSignal.intent = InstallationIntent.PURE
        installationSignal.reason = "纯注册"
    }

    /** 标记当前功能会在宿主运行时就绪后继续安装。 */
    fun markDeferredInstallation(reason: String) {
        require(reason.isNotBlank())
        installationSignal.intent = InstallationIntent.DEFERRED
        installationSignal.reason = reason
    }

    /** 确认宿主运行时能力已经安装。 */
    fun completeDeferredInstallation() {
        if (!hooks.isActive || !hooks.hasFeatureActivity()) return
        val reason = installationSignal.reason
        installationSignal.intent = InstallationIntent.NONE
        installationSignal.reason = ""
        installationSignal.resolved?.invoke(reason)
    }

    internal fun onDeferredResolved(action: (String) -> Unit) {
        installationSignal.resolved = action
    }

    internal fun newInstallation(manager: HookManager): FeatureContext = FeatureContext(
            manager, config, targets, loader, diagnostics, hostPackage, processName,
            hostVersion, framework, moduleApk, preferences, appContext, fallback,
            InstallationSignal(), retried
    )

    internal fun installationIntent(): InstallationIntent = installationSignal.intent

    internal fun installationReason(): String = installationSignal.reason

    /** 取首个方法目标。 */
    fun target(id: String): Method? = members(id).firstOrNull() as? Method

    /** 取全部方法目标。 */
    fun targetList(id: String): List<Method> = members(id).filterIsInstance<Method>()

    /** 取类目标。 */
    fun targetClass(id: String): Class<*>? = members(id).firstOrNull() as? Class<*>

    /** 目标是否可用，未命中时会补解析一次。 */
    fun has(id: String): Boolean = members(id).isNotEmpty()

    /** 先查已解析结果，未命中再走一次补解析并缓存。 */
    private fun members(id: String): List<Any> {
        targets[id]?.let { return it }
        val known = fallback ?: return emptyList()
        synchronized(retried) {
            retried[id]?.let { return it }
            val value = known.resolve(id)
            retried[id] = value
            return value
        }
    }

    /** 是否宿主主进程。 */
    val isMainProcess: Boolean
        get() = hostPackage.isNotEmpty() && hostPackage == processName

    /** 是否小程序或网页沙箱进程。 */
    val isSandboxProcess: Boolean
        get() = hostPackage.isNotEmpty() &&
                (processName.startsWith("$hostPackage:appbrand") ||
                        processName.startsWith("$hostPackage:xweb"))

    /** 业务数据分区，供功能保存本机缓存。 */
    fun dataPreferences(namespace: String): SharedPreferences? =
            appContext?.let { XDataStore.preferences(it, namespace) }
}
