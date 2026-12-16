package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AutoReplyCoordinatorTest {
    @Test fun `多附件中途失败保留提交进度且不记录正文`() {
        val progress = ReplySubmission(3)
        val failure = runCatching {
            progress.track {
                progress.submit { true }
                progress.submit { error("private text") }
            }
        }.exceptionOrNull() as ReplySubmission.Failure
        assertEquals("已提交 1 项，未确认 1 项，未提交 1 项", failure.progress)
    }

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
        val queued = HashMap<String, Int>()
        var beforeSend: () -> Unit = {}
        var submit = true
        val coordinator = AutoReplyCoordinator(account = { owner }, allowed = { _, _ -> allowed },
                schedule = { delay, action -> schedules.add(delay to action); AiCancellation {} },
                generate = { _, _, batch, callback -> batches.add(batch); callbacks.add(callback); AiCancellation {} },
                send = { _, _, batch, _, valid -> beforeSend(); if (valid() && submit) { sent.add(batch.latest.id); true } else false },
                ready = { ready }, clock = { now },
                stateChanged = { _, talker, state, size -> states[talker] = state; queued[talker] = size })
        fun receive(id: Long, talker: String = "friend") = coordinator.receive(owner, talker, id, now, false, text = "问题$id")
        fun mention(id: Long) = coordinator.receive(owner, "group@chatroom", id, now, false, mentioned = true, sender = "alice", text = "问题$id")
        fun start() { val scheduled = schedules[schedules.lastIndex]; now += scheduled.first; scheduled.second() }
        fun complete() = callbacks[callbacks.lastIndex](Result.success("回答"))
    }

    @Test fun `合并仅限同一发送者的四条连续文字`() {
        val s = Setup()
        for (id in 1L..5L) s.coordinator.receive(s.owner, "friend", id, s.now, false, text = "问题$id", combine = true)
        assertEquals(1500L, s.schedules.single().first)
        s.start()
        assertEquals((1L..4L).toList(), s.batches.single().targets.map { it.id })
        val input = AiText.replyContext(emptyList(), s.batches.single(), false).render()
        assertTrue((1..4).all { input.contains("问题$it") })
        s.complete(); s.start()
        assertEquals(5L, s.batches.last().targets.single().id)
    }

    @Test fun `上一条完成后排队的文字只等待剩余合并时间`() {
        val s = Setup()
        s.receive(1)
        s.start()
        s.coordinator.receive(s.owner, "friend", 2, s.now, false, text = "明天", combine = true)
        s.now += 600
        s.complete()
        assertEquals(900L, s.schedules.last().first)
        s.coordinator.receive(s.owner, "friend", 3, s.now, false, text = "天气怎样", combine = true)
        s.start()
        assertEquals(listOf(2L, 3L), s.batches.last().targets.map { it.id })
    }

    @Test fun `合并模式不混合群成员`() {
        val s = Setup()
        for ((index, user) in listOf("a", "b").withIndex())
            s.coordinator.receive(s.owner, "group@chatroom", index + 1L, s.now, false,
                    mentioned = true, sender = user, text = "提问$user", combine = true)
        s.start(); s.complete(); s.start()
        assertEquals(listOf("a", "b"), s.batches.map { it.targets.single().sender })
    }

    @Test fun `不同成员的图片不按占位文字去重`() {
        val s = Setup()
        for (id in 1L..2L) s.coordinator.receive(s.owner, "group@chatroom", id, s.now, false,
                mentioned = true, sender = "member$id", text = "请理解并回复这张图片", type = 3)
        s.start()
        s.complete()
        s.start()
        assertEquals(listOf(1L, 2L), s.batches.map { it.latest.id })
    }

    @Test fun `不同成员发送相同内容只处理一次`() {
        val s = Setup()
        s.coordinator.receive(s.owner, "group@chatroom", 1, s.now, false, mentioned = true, sender = "a", text = "总结今日群聊")
        s.start()
        s.coordinator.receive(s.owner, "group@chatroom", 2, s.now, false, mentioned = true, sender = "b", text = " 总结今日群聊 ")
        s.complete()
        assertEquals(listOf(1L), s.sent)
        assertEquals(1, s.callbacks.size)
        s.coordinator.receive(s.owner, "group@chatroom", 3, s.now, false, mentioned = true, sender = "b", text = "总结今日群聊")
        s.start()
        assertEquals(listOf(1L, 3L), s.batches.map { it.latest.id })
        assertEquals(2, s.callbacks.size)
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
    @Test fun `排队中的会话状态带上剩余条数`() {
        val s = Setup(); s.receive(1); s.start()
        s.receive(2); s.receive(3)
        assertEquals(3, s.queued["friend"])
        s.complete()
        assertEquals(AiReplyState.WAITING, s.states["friend"])
        assertEquals(2, s.queued["friend"])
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

    @Test fun `收到语音或视频不生成回复也不阻断后续文字`() {
        val s = Setup()
        assertEquals("问题", AiMessageContent.replyText(AiMessage(10, s.now, false, "问题"), false))
        assertNotNull(AiMessageContent.replyText(AiMessage(11, s.now, false, "<img/>", 3), false))
        for (type in listOf(34, 43, 62, 0x10000 or 34, 0x10000 or 43)) {
            val message = AiMessage(type.toLong(), s.now, false, "<msg><title>媒体标题</title></msg>", type)
            val text = AiMessageContent.replyText(message, false)
            assertNull(text)
            s.coordinator.receive(s.owner, "friend", message.id, message.at, false,
                    trigger = text != null, text = text.orEmpty(), type = type)
        }
        assertTrue(s.schedules.isEmpty())
        assertTrue(s.callbacks.isEmpty())
        s.receive(1); s.start(); s.complete()
        assertEquals(listOf(1L), s.sent)
    }

    @Test fun `本人发送语音仍取消正在生成的旧回复`() {
        val s = Setup(); s.receive(1); s.start()
        s.coordinator.receive(s.owner, "friend", 2, s.now, true, trigger = false, type = 34)
        s.complete()
        assertTrue(s.sent.isEmpty())
        assertEquals(AiReplyState.CANCELED, s.states["friend"])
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

    @Test fun `群成员同样的追问分别处理`() {
        val s = Setup()
        for (id in 1L..2L) s.coordinator.receive(s.owner, "group@chatroom", id, s.now, false,
                mentioned = true, sender = "member$id", text = "@小明，继续")
        s.start()
        s.complete()
        s.start()
        assertEquals(listOf("member1", "member2"), s.batches.map { it.latest.sender })
    }

    @Test fun `合并消息的其中一句不能替其他成员去重`() {
        val s = Setup()
        for (id in 1L..3L) s.coordinator.receive(s.owner, "group@chatroom", id, s.now, false,
                mentioned = true, sender = if (id == 3L) "bob" else "alice",
                text = if (id == 2L) "杭州" else "查天气", combine = true)
        s.start()
        s.complete()
        s.start()
        assertEquals(listOf(2L, 3L), s.batches.map { it.latest.id })
    }
}
