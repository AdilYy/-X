package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AutoReplyCoordinatorTest {
    private class Setup {
        var owner = "self"
        var allowed = true
        var ready = true
        var now = 1_000_000L
        val schedules = ArrayList<Pair<Long, () -> Unit>>()
        val callbacks = ArrayList<(Result<String>) -> Unit>()
        val batches = ArrayList<AiReplyBatch>()
        val sent = ArrayList<Long>()
        val states = HashMap<String, AiReplyState>()
        var beforeSend: () -> Unit = {}
        var submit = true
        val coordinator = AutoReplyCoordinator(account = { owner }, allowed = { _, _ -> allowed },
                schedule = { delay, action -> schedules.add(delay to action); AiCancellation {} },
                generate = { _, _, batch, callback -> batches.add(batch); callbacks.add(callback); AiCancellation {} },
                send = { _, _, batch, _, valid -> beforeSend(); if (valid() && submit) { sent.add(batch.latest.id); true } else false },
                ready = { ready }, clock = { now }, stateChanged = { _, talker, state -> states[talker] = state })
        fun receive(id: Long, talker: String = "friend") = coordinator.receive(owner, talker, id, now, false, text = "问题$id")
        fun mention(id: Long) = coordinator.receive(owner, "group@chatroom", id, now, false, mentioned = true, sender = "alice", text = "问题$id")
        fun start() { val scheduled = schedules[schedules.lastIndex]; now += scheduled.first; scheduled.second() }
        fun complete() = callbacks[callbacks.lastIndex](Result.success("回答"))
    }

    @Test fun `收到文字立即调度没有人为等待`() {
        val s = Setup(); s.receive(1)
        assertEquals(0L, s.schedules.single().first)
        s.start(); s.complete()
        assertEquals(listOf(1L), s.sent)
    }
    @Test fun `连续消息逐条回复而不覆盖先前任务`() {
        val s = Setup(); s.receive(1); s.start()
        s.receive(2); s.receive(3)
        s.complete(); s.start(); s.complete(); s.start(); s.complete()
        assertEquals(listOf(1L, 2L, 3L), s.sent)
        assertEquals(listOf(1L, 2L, 3L), s.batches.map { it.latest.id })
        assertTrue(s.schedules.all { it.first == 0L })
    }
    @Test fun `同一分钟超过六次并超过六十次仍逐条回复`() {
        val s = Setup()
        repeat(100) { s.receive(it + 1L); s.start(); s.complete() }
        assertEquals(100, s.sent.size)
        assertEquals(1_000_000L, s.now)
    }
    @Test fun `同一会话超过六十条积压仍依次完成`() {
        val s = Setup()
        repeat(80) { s.receive(it + 1L) }
        repeat(80) { s.start(); s.complete() }
        assertEquals((1L..80L).toList(), s.sent)
    }
    @Test fun `多个会话同时收到不受两任务或五十会话丢弃限制`() {
        val s = Setup()
        repeat(60) { s.receive(it + 1L, "friend$it"); s.start() }
        assertEquals(60, s.callbacks.size)
        s.callbacks.forEach { it(Result.success("回复")) }
        assertEquals(60, s.sent.size)
    }
    @Test fun `队列等待超过两分钟也不会丢弃已接收问题`() {
        val s = Setup(); s.receive(1); s.start(); s.receive(2)
        s.now += 180_000; s.complete(); s.start(); s.complete()
        assertEquals(listOf(1L, 2L), s.sent)
    }
    @Test fun `群聊只对每条真实提及逐条回复`() {
        val s = Setup(); s.mention(1); s.start()
        repeat(100) { s.coordinator.receive(s.owner, "group@chatroom", 1000L + it, s.now, false, text = "手写@我") }
        s.mention(2); s.complete(); s.start(); s.complete()
        assertEquals(listOf(1L, 2L), s.sent)
        assertTrue(s.batches.all { it.targets.size == 1 })
    }
    @Test fun `手动回复取消当前及排队消息`() {
        val s = Setup(); s.receive(1); s.start(); s.receive(2)
        s.coordinator.receive(s.owner, "friend", 3, s.now, true)
        s.complete()
        assertTrue(s.sent.isEmpty())
        assertEquals(AiReplyState.CANCELED, s.states["friend"])
    }
    @Test fun `旧调度回调不会取消后来重新收到的新消息`() {
        val s = Setup(); s.receive(1)
        val old = s.schedules[0].second
        s.coordinator.cancelAll(); s.receive(2)
        old(); s.start(); s.complete()
        assertEquals(listOf(2L), s.sent)
    }
    @Test fun `切号关闭或取消后迟到结果不会发送`() {
        for (change in 0..2) {
            val s = Setup(); s.receive(1); s.start()
            when (change) { 0 -> s.owner = "other"; 1 -> s.allowed = false; else -> s.coordinator.cancelAll() }
            s.complete(); assertTrue(s.sent.isEmpty())
        }
    }
    @Test fun `同一事件及重复回调只回复一次`() {
        val s = Setup(); s.receive(1); s.receive(1); s.start(); s.start(); s.complete(); s.complete(); s.receive(1)
        assertEquals(listOf(1L), s.sent)
        assertEquals(1, s.callbacks.size)
    }
    @Test fun `生成失败不会阻塞下一条消息`() {
        val s = Setup(); s.receive(1); s.receive(2); s.start()
        s.callbacks[0](Result.failure(IllegalStateException()))
        s.start(); s.complete()
        assertEquals(listOf(2L), s.sent)
    }
    @Test fun `发送失败不阻塞后续消息`() {
        val s = Setup(); s.receive(1); s.receive(2); s.start(); s.submit = false; s.complete()
        s.submit = true; s.start(); s.complete()
        assertEquals(listOf(2L), s.sent)
    }
    @Test fun `发送前手动操作仍能取消任务`() {
        val s = Setup(); s.receive(1); s.start()
        s.beforeSend = { s.coordinator.cancel(s.owner, "friend") }
        s.complete(); assertTrue(s.sent.isEmpty())
    }
    @Test fun `发送队列晚就绪时保留消息并在可用后处理`() {
        val s = Setup(); s.ready = false; s.receive(1); s.start()
        assertTrue(s.callbacks.isEmpty())
        assertEquals(AiReplyState.UNAVAILABLE, s.states["friend"])
        s.ready = true; s.start(); s.complete()
        assertEquals(listOf(1L), s.sent)
    }
    @Test fun `历史同步未来时间未知群提问者及系统会话不触发`() {
        val s = Setup()
        s.coordinator.receive(s.owner, "friend", 1, s.now - 121_000, false)
        s.coordinator.receive(s.owner, "friend", 2, s.now + 6000, false)
        s.coordinator.receive(s.owner, "filehelper", 3, s.now, false)
        s.coordinator.receive(s.owner, "group@chatroom", 4, s.now, false, mentioned = true, sender = "")
        assertTrue(s.schedules.isEmpty())
    }
    @Test fun `取消一个会话不影响其他会话`() {
        val s = Setup(); s.receive(1, "alice"); s.start(); s.receive(2, "bob"); s.start()
        s.coordinator.cancel(s.owner, "alice")
        s.callbacks[0](Result.success("旧")); s.callbacks[1](Result.success("新"))
        assertEquals(listOf(2L), s.sent)
    }
}
