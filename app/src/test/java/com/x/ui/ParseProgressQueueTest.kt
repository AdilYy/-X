package com.x.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 解析进度的合并、结束与轮次隔离单测。 */
class ParseProgressQueueTest {
    @Test
    fun `连续目标更新只排一个任务并展示最新进度`() {
        val queue = ParseProgressQueue()
        val token = queue.begin()
        var scheduled = 0
        for (done in 1..67) {
            if (queue.offer(ParseProgress(done, 67, "id$done", "目标$done")) != null) scheduled++
        }
        assertEquals(1, scheduled)
        assertEquals(ParseProgress(67, 67, "id67", "目标67"), queue.take(token))
        assertNotNull(queue.offer(ParseProgress(68, 68)))
    }

    @Test
    fun `上一轮的刷新不能消费新一轮进度`() {
        val queue = ParseProgressQueue()
        val old = queue.begin()
        queue.offer(ParseProgress(1, 2))
        val current = queue.begin()
        queue.offer(ParseProgress(2, 3))
        assertNull(queue.take(old))
        assertNull(queue.offer(ParseProgress(3, 3)))
        assertEquals(ParseProgress(3, 3), queue.take(current))
    }

    @Test
    fun `解析结束后丢弃延迟刷新和迟到进度`() {
        val queue = ParseProgressQueue()
        val token = queue.begin()
        queue.offer(ParseProgress(1, 2))
        queue.stop()
        assertNull(queue.take(token))
        assertNull(queue.offer(ParseProgress(2, 2)))
        assertFalse(queue.isActive(token))
    }

    @Test
    fun `新的解析不会被上一轮延迟关闭`() {
        val queue = ParseProgressQueue()
        queue.begin()
        val close = queue.stop()
        queue.begin()
        assertFalse(queue.isCurrent(close))
        assertEquals(ParseProgress(), queue.latest())
    }

    @Test
    fun `索引解析与安装共用连续进度区间`() {
        val queue = ParseProgressQueue()
        val token = queue.begin()
        queue.offer(ParseProgress(3, 70, "id", "目标"))
        assertTrue(queue.latest().fraction in 0.30f..0.92f)
        assertNull(queue.phase(ParsePhase.INDEXING))
        assertEquals(ParsePhase.INDEXING, queue.take(token)?.phase)
        assertEquals(0.03f, queue.latest().fraction, 0f)
        assertNotNull(queue.phase(ParsePhase.RESOLVING))
        assertTrue(queue.latest().fraction in 0.30f..0.92f)
        assertEquals(3, queue.take(token)?.done)
        assertNotNull(queue.phase(ParsePhase.INSTALLING))
        assertEquals(0.94f, queue.take(token)!!.fraction, 0f)
    }

    @Test
    fun `目标进度不会倒退且重复事件不排任务`() {
        val queue = ParseProgressQueue()
        val token = queue.begin()
        queue.offer(ParseProgress(40, 70))
        queue.take(token)
        assertNull(queue.offer(ParseProgress(39, 70)))
        assertNull(queue.offer(ParseProgress(40, 70)))
        assertNull(queue.take(token))
        assertEquals(40, queue.latest().done)
        assertNotNull(queue.offer(ParseProgress(71, 70)))
        assertEquals(70, queue.take(token)?.done)
        assertEquals(0.92f, queue.latest().fraction, 0.00001f)
    }

    @Test
    fun `阶段切换不能复活结束或上一轮的回调`() {
        val queue = ParseProgressQueue()
        val old = queue.begin()
        queue.phase(ParsePhase.INDEXING)
        queue.stop()
        assertNull(queue.phase(ParsePhase.RESOLVING))
        val current = queue.begin()
        queue.phase(ParsePhase.INSTALLING)
        assertNull(queue.take(old))
        assertEquals(ParsePhase.INSTALLING, queue.take(current)?.phase)
        assertEquals(0.94f, queue.latest().fraction, 0f)
    }

    @Test
    fun `进入安装后忽略迟到的索引与目标回调`() {
        val queue = ParseProgressQueue()
        val token = queue.begin()
        queue.offer(ParseProgress(70, 70))
        queue.phase(ParsePhase.INSTALLING)
        queue.take(token)
        assertNull(queue.offer(ParseProgress(60, 70)))
        assertNull(queue.phase(ParsePhase.INDEXING))
        assertEquals(ParsePhase.INSTALLING, queue.latest().phase)
    }

    @Test
    fun `跨阶段与目标总数变化时显示不倒退`() {
        val motion = ParseProgressMotion()
        val events = listOf(
                ParseProgress(),
                ParseProgress(0, 70),
                ParseProgress(0, 70, phase = ParsePhase.INDEXING),
                ParseProgress(1, 70),
                ParseProgress(60, 70),
                ParseProgress(60, 100),
                ParseProgress(100, 100),
                ParseProgress(100, 100, phase = ParsePhase.INSTALLING),
                ParseProgress(phase = ParsePhase.COMPLETE)
        )
        var previous = 0f
        for (event in events) repeat(200) {
            val next = motion.advance(event, 16L)
            assertTrue(next >= previous)
            assertTrue(next - previous <= 16f / 1_800f + 0.00001f)
            if (event.phase != ParsePhase.COMPLETE) assertTrue(next < 1f)
            previous = next
        }
        assertEquals(1f, previous, 0f)
    }

    @Test
    fun `长耗时索引持续前进但完成前不会到百分之百`() {
        val motion = ParseProgressMotion()
        val indexing = ParseProgress(phase = ParsePhase.INDEXING)
        repeat(100) { motion.advance(indexing, 16L) }
        val first = motion.fraction
        repeat(2_000) { motion.advance(indexing, 16L) }
        assertTrue(motion.fraction > first)
        assertTrue(motion.fraction <= 0.28f)
        repeat(10_000) { motion.advance(ParseProgress(phase = ParsePhase.INSTALLING), 16L) }
        assertTrue(motion.fraction < 1f)
        repeat(200) { motion.advance(ParseProgress(phase = ParsePhase.COMPLETE), 16L) }
        assertEquals(1f, motion.fraction, 0f)
    }

    @Test
    fun `首次显示已完成结果与长帧也从零平缓补齐`() {
        val motion = ParseProgressMotion()
        assertTrue(motion.advance(ParseProgress(phase = ParsePhase.COMPLETE), 5_000L) < 0.04f)
        repeat(200) { motion.advance(ParseProgress(phase = ParsePhase.COMPLETE), 16L) }
        assertEquals(1f, motion.fraction, 0f)
    }
}
