package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiReplyHistoryTest {
    private var now = 2_000_000L
    private val room = "team@chatroom"
    private val memory = AiReplyMemory { now }

    private fun batch(id: Long, text: String, sender: String = "alice") =
            AiReplyBatch(listOf(AiReplyTarget(id, now, sender, text)))

    private fun recall(target: AiReplyBatch, owner: String = "me", talker: String = room, since: Long = 0,
                       selected: List<AiMessage> = emptyList()) =
            memory.recall(owner, talker, target, since, AiReplyHistory.Query(target), selected)

    @Test fun `刷屏后保留提问人修正及话题线索并按时间排列`() {
        val target = batch(100, "@本人 杭州天气呢")
        val rows = listOf(AiMessage(1, now - 5000, false, "bob:\n杭州西湖"),
                AiMessage(2, now - 4000, false, "alice:\n不对，后天去"),
                AiMessage(3, now - 3000, false, "bob:\n打游戏"),
                AiMessage(4, now - 2000, true, "@bob 杭州天气"),
                AiMessage(5, now - 1000, false, "bob:\n<img/>", 3),
                AiMessage(101, now, false, "alice:\n未来")) +
                (6L..99L).map { AiMessage(it, now - 100, false, "bob:\n哈哈") }
        val (kept, priority) = AiReplyHistory.select(rows.reversed(), "me", room, target, AiReplyHistory.Query(target), setOf(4))
        val short = AiText.replyContext(kept, target, true, priority = priority).render(compact = true)
        assertTrue(short.contains("不对，后天去"))
        assertTrue(short.indexOf("杭州西湖") in 0 until short.indexOf("不对，后天去"))
        assertEquals(listOf(1L, 2L, 99L), kept.map { it.id })
    }

    @Test fun `只在原账号会话和群成员追问时调用记忆`() {
        memory.remember("me", room, batch(1, "杭州天气"), "明天有雨")
        now += 100
        val target = batch(2, "@小明 那后天呢")
        assertTrue(recall(target).single().question.contains("杭州天气"))
        assertTrue(recall(batch(3, "杭州美食")).isNotEmpty())
        assertTrue(recall(batch(4, "帮我写诗")).isEmpty())
        assertTrue(recall(target, owner = "other").isEmpty())
        assertTrue(recall(target, talker = "other@chatroom").isEmpty())
        assertTrue(recall(batch(2, "继续", "bob")).isEmpty())
        assertTrue(recall(batch(2, "继续", "")).isEmpty())
        assertTrue(recall(target, since = now).isEmpty())
        now += 20 * 60_000L
        assertTrue(recall(batch(3, "继续")).isEmpty())
    }

    @Test fun `清空指定会话不影响其他会话并限制轮数`() {
        for (id in 1L..4L) {
            memory.remember("me", room, batch(id, if (id == 1L) "问题1" else "继续$id"), "答案$id")
            now += 100
        }
        memory.remember("me", "friend", batch(5, "出差"), "上海")
        val target = batch(6, "继续")
        val turns = recall(target)
        assertEquals(3, turns.size)
        assertTrue(turns.first().answer.contains("答案2"))
        val plan = AiText.replyContext(emptyList(), target, true, memory = turns)
        assertEquals("答案4", plan.turns(compact = true).single().answer)
        assertTrue(plan.render(compact = true).endsWith("继续"))
        memory.clear("me", room)
        assertTrue(recall(target).isEmpty())
        assertTrue(recall(target, talker = "friend").isNotEmpty())
        memory.clear()
        assertTrue(recall(target, talker = "friend").isEmpty())
    }

    @Test fun `不带入提问之后才提交的回答或媒体标记`() {
        val target = batch(2, "继续")
        now++
        memory.remember("me", room, batch(1, "问"), "晚到的回复")
        assertTrue(recall(target).isEmpty())
        memory.clear()
        memory.remember("me", room, batch(3, "画图"), AiCall.MEDIA_ONLY)
        assertTrue(recall(batch(4, "继续")).isEmpty())
    }

    @Test fun `图片只从相关历史选择且当前引用可回查原图`() {
        val md5 = "a".repeat(32)
        val rows = listOf(AiMessage(1, now - 50, false, "bob:\n<img md5='$md5'/>", 3, "original"),
                AiMessage(2, now - 10, false, "alice:\n<img/>", 3, "mine"))
        val target = batch(3, "看看这张图")
        val kept = AiReplyHistory.select(rows, "me", room, target, AiReplyHistory.Query(target), emptySet()).rows
        assertEquals(listOf(2L), kept.map { it.id })
        val quote = target.latest.copy(type = 49, rawContent = "<appmsg><type>57</type><refermsg><content>&lt;img md5='$md5'/&gt;</content></refermsg></appmsg>")
        assertEquals("original", AiReplyImages.select(kept, quote, originals = rows).attached.first().path)
    }

    @Test fun `追问只接续最近话题并保留选项对应的原始问答`() {
        memory.remember("me", room, batch(1, "杭州天气"), "有雨")
        memory.remember("me", room, batch(2, "推荐两本书"), "1. 小王子 2. 活着")
        memory.remember("me", room, batch(3, "@本人 2"), "活着是余华的作品")
        val turns = recall(batch(4, "详细介绍"))
        assertEquals(listOf("1. 小王子 2. 活着", "活着是余华的作品"), turns.map { it.answer })
        assertTrue(recall(batch(5, "换个话题，杭州天气")).isEmpty())
    }

    @Test fun `私聊中的历史问答与角色消息不重复`() {
        memory.remember("me", "friend", batch(1, "帮我选书"), "小王子")
        val rows = listOf(AiMessage(1, now, false, "帮我选书"), AiMessage(2, now, true, "小王子"))
        val target = batch(3, "为什么")
        val turns = recall(target, talker = "friend", selected = rows)
        val plan = AiText.replyContext(rows, target, false, memory = turns)
        assertEquals("小王子", plan.turns(false).single().answer)
        assertFalse(plan.render().contains("小王子") || plan.render().contains("帮我选书"))
    }

    @Test fun `其他群成员的历史引用可读但不携带其图片`() {
        val raw = "bob:\n<appmsg><type>57</type><title>杭州风景</title><refermsg><content>&lt;img md5='0123456789abcdef0123456789abcdef'/&gt;</content></refermsg></appmsg>"
        val row = AiMessage(1, now - 2000, false, raw, 49)
        val target = batch(2, "杭州有什么景点")
        val result = AiReplyHistory.select(listOf(row), "me", room, target, AiReplyHistory.Query(target), emptySet())
        assertEquals(listOf(row), result.rows)
        assertTrue(result.imageRows.isEmpty())
    }
}
