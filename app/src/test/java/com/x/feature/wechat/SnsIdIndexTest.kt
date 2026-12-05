package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class SnsIdIndexTest {

    @Test
    fun concurrentReadsShareOneLazyLoad() {
        val index = SnsIdIndex()
        val loadCount = AtomicInteger()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val reads = (0 until 32).map {
                pool.submit<Boolean> {
                    start.await()
                    index.contains("saved") {
                        loadCount.incrementAndGet()
                        setOf("saved")
                    }
                }
            }
            start.countDown()
            reads.forEach { assertTrue(it.get()) }
            assertEquals(1, loadCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun updatesStayVisibleAndSnapshotsAreStable() {
        val index = SnsIdIndex()
        val load = { setOf("saved") }
        val original = index.snapshot(load)

        index.update("saved", false, load) {}
        index.update("new", true, load) {}

        assertEquals(setOf("saved"), original)
        assertFalse(index.contains("saved", load))
        assertTrue(index.contains("new", load))
        assertEquals(setOf("new"), index.snapshot(load))
    }
}
