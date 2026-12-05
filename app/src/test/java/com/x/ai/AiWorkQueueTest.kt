package com.x.ai

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class AiWorkQueueTest {
    @Test fun `排入主线程的结果仍可单独取消`() {
        val deliveries = LinkedBlockingQueue<() -> Unit>()
        val queue = AiWorkQueue({ deliveries.add(it) })
        var delivered = false
        try {
            val job = queue.submit(block = { "结果" }) { delivered = true }
            val delivery = requireNotNull(deliveries.poll(5, TimeUnit.SECONDS))
            job.cancel()
            delivery()
            assertFalse(delivered)
        } finally { queue.close() }
    }

    @Test fun `取消全部会取消已排队的结果派发`() {
        val deliveries = LinkedBlockingQueue<() -> Unit>()
        val queue = AiWorkQueue({ deliveries.add(it) })
        var delivered = false
        try {
            queue.submit(block = { "结果" }) { delivered = true }
            val delivery = requireNotNull(deliveries.poll(5, TimeUnit.SECONDS))
            queue.cancelAll()
            delivery()
            assertFalse(delivered)
        } finally { queue.close() }
    }

    @Test fun `取消尚未执行的任务同时取消请求且不执行正文`() {
        val worker = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blocker = worker.submit { entered.countDown(); release.await(5, TimeUnit.SECONDS) }
        val executed = AtomicBoolean()
        val cancelled = AtomicBoolean()
        val queue = AiWorkQueue({ it() }, worker)
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val job = queue.submit(AiCancellation { cancelled.set(true) }, block = { executed.set(true) }) { fail("不应派发") }
            job.cancel()
            release.countDown()
            blocker.get(5, TimeUnit.SECONDS)
            worker.submit {}.get(5, TimeUnit.SECONDS)
            assertTrue(cancelled.get())
            assertFalse(executed.get())
        } finally { release.countDown(); queue.close() }
    }

    @Test fun `关闭通道作废已完成的结果并拒绝新任务`() {
        val deliveries = LinkedBlockingQueue<() -> Unit>()
        val queue = AiWorkQueue({ deliveries.add(it) })
        var delivered = false
        try {
            queue.submit(block = { "结果" }) { delivered = true }
            val delivery = requireNotNull(deliveries.poll(5, TimeUnit.SECONDS))
            queue.close()
            delivery()
            assertFalse(delivered)
            assertTrue(runCatching { queue.submit(block = { "过期" }) {} }.isFailure)
        } finally { queue.close() }
    }
}
