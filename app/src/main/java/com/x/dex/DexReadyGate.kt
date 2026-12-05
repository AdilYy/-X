package com.x.dex

import android.os.SystemClock
import com.x.core.XLog

/** 等待当前环境的缓存桶完成解析。 */
internal object DexReadyGate {
    private const val POLL_MS = 100L

    /** 等待结果，「复用别进程结果」和「本来就有缓存」要分开记。 */
    enum class Result {
        /** 进来时缓存已经就绪。 */
        READY,

        /** 等到别的进程写完缓存。 */
        FILLED,

        /** 超时仍未就绪，本轮降级为只读缓存，不再自己扫描。 */
        TIMEOUT
    }

    fun await(pool: DexCachePool, scope: String, timeoutMs: Long): Result {
        if (pool.ready(scope)) return Result.READY
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) return Result.TIMEOUT
            try {
                Thread.sleep(minOf(POLL_MS, remaining))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return Result.TIMEOUT
            }
            if (pool.ready(scope)) {
                XLog.i("X/Dex", "复用其他进程刚完成的解析结果：$scope")
                return Result.FILLED
            }
        }
    }
}
