package com.x.hook

/** 宿主进程的钩子管理入口。 */
object HookRuntime {

    @Volatile
    private var manager: HookManager? = null

    /** 绑定钩子管理。 */
    fun bind(value: HookManager?) {
        manager = value
    }

    val apiVersion: Int? get() = manager?.apiVersion

    /** 框架名称、版本与接口版本，例如 `LSPosed 2.2.1 (7948) API 102`。 */
    val frameworkLabel: String?
        get() = manager?.let { hook ->
            buildString {
                append(hook.frameworkName.ifBlank { "未知框架" })
                if (hook.frameworkVersion.isNotBlank()) append(' ').append(hook.frameworkVersion)
                if (hook.frameworkVersionCode > 0L) append(" (").append(hook.frameworkVersionCode).append(')')
                append(" API ").append(hook.apiVersion)
            }
        }

    /** 取钩子管理。 */
    fun hooks(): HookManager? = manager
}
