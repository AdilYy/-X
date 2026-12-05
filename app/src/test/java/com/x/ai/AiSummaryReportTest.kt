package com.x.ai

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class AiSummaryReportTest {
    @Test fun `群总结素材按宿主名字标注并统计实际文字和小时`() {
        val calls = ArrayList<Pair<String, String?>>()
        val stats = AiSummaryCollector("self", "group@chatroom", { id, group -> calls.add(id to group); if (id == "alice") "群昵称" else "备注" }, ZoneId.of("UTC"))
        val at = 1_800_000_000_000L
        assertTrue(stats.add(AiMessage(1, at, false, "alice:\n下周一见"))!!.endsWith("群昵称：下周一见"))
        stats.add(AiMessage(2, at, false, "alice:\n确认"))
        stats.add(AiMessage(3, at, true, "好的"))
        stats.add(AiMessage(4, at, false, "没有发送者前缀的文字"))
        assertNull(stats.add(AiMessage(5, at, false, " \n")))
        val result = stats.snapshot()
        assertEquals(4L, result.messages)
        assertEquals(2, result.participants)
        assertEquals(1L, result.unknownSenders)
        assertEquals(4L, result.hours.sum())
        assertEquals(listOf(AiSummaryMember("群昵称", 2), AiSummaryMember("我", 1)), result.members)
        assertEquals(listOf("alice" to "group@chatroom"), calls)
    }

    @Test fun `私聊正文冒号换行保持原文且自己不算对方`() {
        val stats = AiSummaryCollector("self", "friend", { _, group -> assertNull(group); "朋友 备注" })
        val text = "计划：\n一、出发\n二、集合"
        assertTrue(stats.add(AiMessage(1, 1_800_000_000_000L, false, text))!!.endsWith("朋友 备注：$text"))
        assertEquals(1, stats.snapshot().participants)
    }

    @Test fun `总结分区保留空标题段和不同格式标题`() {
        val result = AiSummarySections.parse("开场\n\n【话题】\n正文\n【空章节】\n## 后续\n下一步")
        assertEquals(listOf("内容概览", "话题", "空章节", "后续"), result.map { it.title })
        assertEquals(listOf("开场", "正文", "", "下一步"), result.map { it.body })
    }

    @Test fun `超长正文按展示块排版不截断也不拆坏表情`() {
        val text = "长正文😀".repeat(5000)
        val section = AiSummarySection("详情", text)
        val blocks = AiSummarySections.blocks(section)
        assertTrue(blocks.size > 2)
        assertEquals(text, blocks.joinToString("") { it.body })
        assertTrue(blocks.all { !it.body.first().isLowSurrogate() && !it.body.last().isHighSurrogate() })
    }

    @Test fun `文字图片与发送文档包含同一份完整正文和统计`() {
        val body = "【主要话题】\n真实约定😀\n\n**后续**\n" + "保留内容。".repeat(1200)
        val stats = AiSummaryStats(12, 2, 1, List(24) { if (it == 9) 12L else 0L }, listOf(AiSummaryMember("好友备注", 7)))
        val document = AiSummaryReport("会话", null, "智能摘要", body, stats).document()
        val plain = document.plainText()
        assertTrue(plain.startsWith("会话 · 聊天总结\n智能摘要"))
        assertTrue(plain.contains("消息总数 12 条"))
        assertTrue(plain.contains("09时 12 条"))
        assertTrue(plain.contains("好友备注 · 7 条"))
        assertEquals("真实约定😀", document.sections.first { it.title == "主要话题" }.body)
        assertEquals("保留内容。".repeat(1200), document.sections.last().body)
        assertEquals("后续", document.sections.last().title)
        assertTrue(plain.endsWith(document.sections.last().body))
    }

    @Test fun `多媒体归类互斥并排除系统提示和嵌套引用重复计数`() {
        val collector = AiSummaryCollector("self", "g@chatroom", { id, _ -> if (id == "a") "同名" else "同名" })
        val types = listOf(1, 3, 43, 34, 47, 0x1a000031, 49, 49, 10000)
        val content = listOf("a:\n文字😀", "a:\n<img/>", "b:\n<videomsg/>", "b:\n<voicemsg/>", "a:\n<emoji/>",
                "a:\n<appmsg><type>2001</type></appmsg>", "b:\n<appmsg><type>2000</type></appmsg>",
                "a:\n<appmsg><type>57</type><title>已确认</title><refermsg><type>1</type><content>明天十点</content></refermsg></appmsg>", "通知")
        val lines = types.mapIndexedNotNull { index, type -> collector.add(AiMessage(index.toLong() + 1, 1_800_000_000_000L, false, content[index], type)) }
        val stats = collector.snapshot()
        assertEquals(8L, stats.messages)
        assertEquals(8L, stats.kinds.values.sum())
        assertEquals(8L, stats.hours.sum())
        assertEquals(2, stats.participants)
        assertEquals(2, stats.members.size)
        assertEquals(1L, stats.kinds[AiMessageKind.RED_PACKET])
        assertEquals(1L, stats.kinds[AiMessageKind.TRANSFER])
        assertEquals(2, lines.size)
        assertTrue(lines.last().contains("已确认") && lines.last().contains("明天十点"))
    }

    @Test fun `微信通话记录单独统计且不作为可读总结正文`() {
        val collector = AiSummaryCollector("self", "friend", { _, _ -> "" }, ZoneId.of("UTC"))
        val call = AiMessage(1, 1_800_000_000_000L, false, "<voipmsg />", type = 0x1a000032)
        assertEquals(AiMessageKind.CALL, AiMessageContent.kind(call))
        assertNull(collector.add(call))
        val unknown = call.copy(id = 2, text = "<unknown />", type = 77)
        assertEquals(AiMessageKind.OTHER, AiMessageContent.kind(unknown))
        assertNull(collector.add(unknown))
        val stats = collector.snapshot()
        assertEquals(2L, stats.messages)
        assertEquals(1L, stats.kinds[AiMessageKind.CALL])
        assertEquals(1L, stats.kinds[AiMessageKind.OTHER])
        assertTrue(stats.types().contains("通话" to 1L))
    }

    @Test fun `文字里的支付XML和表情符号不改变消息类型`() {
        val message = AiMessage(1, 1, false, "<appmsg><type>2001</type></appmsg>😀")
        assertEquals(AiMessageKind.TEXT, AiMessageContent.kind(message))
        assertEquals(AiMessageKind.VIDEO, AiMessageContent.kind(message.copy(type = 62)))
    }
}
