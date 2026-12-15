package com.x.diagnostics

import android.os.SystemClock
import com.x.core.XLog
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 主进程启动及回到前台时复核适配环境。 */
internal class AdaptationMonitor(
        initial: String, retry: Boolean,
        private val probe: () -> String?,
        private val submit: () -> Unit = { AdaptationCheck.recheckAsync(automatic = true) { } }
) {
    private var checked = initial
    private var retries = if (retry) 2 else 0
    private var lastForeground = 0L
    private var scheduled = false

    @Synchronized fun completed(scope: String, success: Boolean) {
        if (checked != scope) retries = 2
        checked = scope
        if (success) retries = 0
    }

    @Synchronized fun foreground() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastForeground < 15_000 || scheduled) return
        lastForeground = now
        scheduled = true
        worker.schedule({
            synchronized(this) { scheduled = false }
            inspect()
        }, 1, TimeUnit.SECONDS)
    }

    fun start() {
        for (seconds in listOf(2L, 6L, 15L, 45L)) worker.schedule(::inspect, seconds, TimeUnit.SECONDS)
    }

    internal fun inspect() {
        try {
            val current = probe() ?: return
            synchronized(this) {
                if (current == checked) {
                    if (retries == 0) return
                    retries--
                }
            }
            submit()
        } catch (error: Exception) {
            XLog.w("X/Dex", "环境检查失败：${XLog.errorType(error)}")
        }
    }

    private companion object {
        val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "X-Environment").apply { isDaemon = true } }
    }
}
