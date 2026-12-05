package com.x.hook

/** 单个功能的钩子安装与回滚。 */
internal class HookInstallation<T>(
        private val release: (T) -> Unit,
        private val onFailure: (String, Boolean) -> Unit = { _, _ -> }
) {
    private val handles = ArrayList<T>()
    private val requiredFailures = LinkedHashSet<String>()
    private val optionalFailures = LinkedHashSet<String>()
    private val cleanups = ArrayList<() -> Unit>()
    private var completed = false
    private var activity = false
    @Volatile var isActive = true
        private set

    @Synchronized
    fun install(id: String, required: Boolean = true, action: () -> T): T? {
        if (!isActive) return null
        return try {
            action().also {
                handles.add(it)
                activity = true
            }
        } catch (_: Throwable) {
            (if (required) requiredFailures else optionalFailures).add(id)
            if (completed && required) rollback()
            onFailure(id, required)
            null
        }
    }

    @Synchronized
    fun complete(commit: () -> Unit = {}): List<String> {
        check(isActive) { "安装已回滚" }
        check(requiredFailures.isEmpty()) { "必需钩子安装失败：${requiredFailures.joinToString()}" }
        completed = true
        commit()
        return optionalFailures.toList()
    }

    @Synchronized
    fun onRollback(action: () -> Unit) {
        if (isActive) cleanups.add(action) else runCatching(action)
    }

    @Synchronized
    fun rollback() {
        if (!isActive) return
        isActive = false
        handles.asReversed().forEach { runCatching { release(it) } }
        handles.clear()
        cleanups.asReversed().forEach { runCatching(it) }
        cleanups.clear()
    }

    @Synchronized
    fun markActivity() {
        if (isActive) activity = true
    }

    @Synchronized
    fun hasActivity(): Boolean = activity
}
