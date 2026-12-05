package com.x.hook

import com.x.core.XLog
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** Hook 句柄管理。 */
class HookManager private constructor(
        private val framework: XposedInterface,
        private val tag: String,
        private val registry: Registry,
        private val installation: HookInstallation<XposedInterface.HookHandle>?
) {
    constructor(framework: XposedInterface, tag: String) : this(framework, tag, Registry(), null)

    private class Registry {
        val handles = LinkedHashSet<XposedInterface.HookHandle>()
        val shared = HashMap<String, HookManager>()
    }

    fun forFeature(onFailure: (String, Boolean) -> Unit): HookManager = HookManager(
            framework, tag, registry,
            HookInstallation({ handle ->
                try { handle.unhook() } finally { synchronized(registry) { registry.handles.remove(handle) } }
            }, onFailure)
    )

    fun complete(commit: () -> Unit = {}): List<String> = installation?.complete(commit).orEmpty()

    fun rollback() { installation?.rollback() }

    val apiVersion: Int get() = framework.apiVersion

    val frameworkName: String get() = framework.frameworkName.trim()

    val frameworkVersion: String get() = framework.frameworkVersion.trim()

    val frameworkVersionCode: Long get() = framework.frameworkVersionCode

    val isActive: Boolean get() = installation?.isActive != false

    fun onRollback(action: () -> Unit) { installation?.onRollback(action) }

    /** 当前功能是否登记了实际钩子或共享钩子。 */
    internal fun hasFeatureActivity(): Boolean = installation?.hasActivity() == true

    fun shared(id: String, block: (HookManager) -> Unit) {
        synchronized(registry.shared) {
            registry.shared[id]?.takeIf { it.isActive }?.let {
                installation?.markActivity()
                return
            }
            val manager = forFeature { hook, _ -> XLog.w(tag, "共享钩子失败 $id: $hook") }
            try {
                block(manager)
                manager.complete()
                check(manager.hasFeatureActivity()) { "共享钩子未安装：$id" }
                registry.shared[id] = manager
                installation?.markActivity()
            } catch (error: Throwable) {
                manager.rollback()
                throw error
            }
        }
    }

    fun optionalHook(
            executable: Executable?, hooker: XposedInterface.Hooker?, id: String
    ): XposedInterface.HookHandle? = install(executable, hooker, id, false)

    fun hook(
            executable: Executable?,
            hooker: XposedInterface.Hooker?,
            id: String
    ): XposedInterface.HookHandle? = install(executable, hooker, id, true)

    private fun install(
            executable: Executable?, hooker: XposedInterface.Hooker?, id: String, required: Boolean
    ): XposedInterface.HookHandle? {
        val action = {
            requireNotNull(executable) { "Hook 目标为空：$id" }
            requireNotNull(hooker) { "Hook 回调为空：$id" }
            val guarded = XposedInterface.Hooker { chain ->
                if (installation?.isActive == false) chain.proceed() else hooker.intercept(chain)
            }
            framework.hook(executable).setId(id).intercept(guarded).also { handle ->
                synchronized(registry) { registry.handles.add(handle) }
            }
        }
        installation?.let { return it.install(id, required, action) }
        if (executable == null || hooker == null) {
            XLog.e(tag, "Hook 参数为空：$id")
            return null
        }
        return try {
            action()
        } catch (t: Throwable) {
            XLog.e(tag, "Hook 安装失败：${executable.declaringClass.name}#${executable.name}，编号 $id", t)
            null
        }
    }

    fun count(): Int = synchronized(registry) { registry.handles.size }
}
