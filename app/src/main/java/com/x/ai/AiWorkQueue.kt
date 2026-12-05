package com.x.ai

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 可取消的后台工作与结果派发。 */
internal class AiWorkQueue(
        private val dispatch: (() -> Unit) -> Unit,
        private val worker: ExecutorService = Executors.newFixedThreadPool(2) {
            Thread(it, "X-AI").apply { isDaemon = true }
        }
) {
    private val active = ConcurrentHashMap.newKeySet<AiCancellation>()
    private val closed = AtomicBoolean()

    fun <T> submit(
            call: AiCancellation? = null, onMain: Boolean = true,
            block: () -> T, callback: (Result<T>) -> Unit
    ): AiCancellation {
        check(!closed.get()) { "AI 通道已关闭" }
        val stopped = AtomicBoolean()
        val future = AtomicReference<Future<*>?>()
        lateinit var cancellation: AiCancellation
        cancellation = AiCancellation {
            stopped.set(true)
            call?.cancel()
            future.get()?.cancel(false)
            active.remove(cancellation)
        }
        active.add(cancellation)
        if (closed.get()) { cancellation.cancel(); error("AI 通道已关闭") }
        try {
            future.set(worker.submit run@{
                if (stopped.get()) return@run
                val result = runCatching(block)
                val deliver = {
                    try { if (!stopped.get()) callback(result) }
                    finally { active.remove(cancellation) }
                }
                try { if (onMain) dispatch(deliver) else deliver() }
                catch (error: Throwable) { active.remove(cancellation); throw error }
            })
            if (stopped.get()) future.get()?.cancel(false)
        } catch (error: Throwable) { cancellation.cancel(); throw error }
        return cancellation
    }

    fun cancelAll() { active.toList().forEach { it.cancel() } }

    fun close() {
        closed.set(true)
        cancelAll()
        worker.shutdown()
    }
}
