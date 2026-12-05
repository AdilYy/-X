package com.x.feature.wechat

/** 长按菜单目标的限时快照。 */
internal class MenuSnapshot<T>(
        private val ttlMs: Long = 20_000L,
        private val now: () -> Long = System::currentTimeMillis
) {
    private data class Entry<T>(val value: T, val capturedAt: Long)
    private var entry: Entry<T>? = null

    @Synchronized
    fun capture(value: T?) {
        entry = value?.let { Entry(it, now()) }
    }

    @Synchronized
    fun current(): T? {
        val snapshot = entry ?: return null
        if (now() - snapshot.capturedAt in 0..ttlMs) return snapshot.value
        entry = null
        return null
    }
}

/** 菜单原生分发与模块动作的执行顺序。 */
internal object ChatMenuDispatch {
    fun run(
            proceedFirst: Boolean,
            proceed: () -> Any?,
            action: () -> Boolean,
            onFailure: (Throwable) -> Unit = {}
    ): Any? {
        if (proceedFirst) {
            val result = try { proceed() } catch (error: Throwable) { onFailure(error); null }
            try { action() } catch (error: Throwable) { onFailure(error) }
            return result
        }
        val handled = try { action() } catch (error: Throwable) { onFailure(error); false }
        return if (handled) null else proceed()
    }
}
