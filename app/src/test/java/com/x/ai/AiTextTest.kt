package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiTextTest {
    @Test fun `上下文按时间排序并保留消息编号`() {
        val input = listOf(AiMessage(2, 20, true, "第二条"), AiMessage(1, 10, false, "第一条"))
        assertEquals("[1] 对方：第一条\n[2] 我：第二条", AiText.transcript(input))
    }

    @Test fun `回复背景和提问不受旧字符上限截断`() {
        val background = "早期背景" + "字".repeat(40_000)
        val question = "当前提问" + "文".repeat(40_000)
        val text = AiText.replyInput(listOf(AiMessage(1, 1, true, background)),
                AiReplyBatch(listOf(AiReplyTarget(2, 2, text = question))), false)
        assertTrue(text.contains(background))
        assertTrue(text.contains(question))
    }

    @Test fun `域名与版本根路径可生成完整端点`() {
        assertEquals("https://example.com/v1/chat/completions", AiOptions("https://example.com").endpoint())
        assertEquals("https://example.com/v4/chat/completions", AiOptions("https://example.com/v4/").endpoint())
        assertEquals("https://example.com/custom/chat/completions", AiOptions("https://example.com/custom").endpoint())
    }

    @Test fun `端点拒绝凭据与查询参数`() {
        for (address in listOf("file:///secret", "https://key@example.com", "https://example.com?a=key")) {
            assertTrue(runCatching { AiOptions(address).endpoint() }.isFailure)
        }
    }

    @Test fun `普通单聊识别排除群和系统会话`() {
        assertTrue(AiText.singleChat("wxid_friend"))
        for (id in listOf("", "123@chatroom", "gh_official", "filehelper", "weixin", "notifymessage", "qqmail", "weixinreminder", "bad\u0000id")) assertFalse(AiText.singleChat(id))
    }

    @Test fun `两种完整端点和模型列表使用相同服务根路径`() {
        for (suffix in listOf("/v1", "/v1/chat/completions", "/v1/responses", "/v1/models")) {
            assertEquals("https://example.com/v1/responses", AiOptions("https://example.com$suffix", format = AiFormat.RESPONSES).endpoint())
            assertEquals("https://example.com/v1/models", AiOptions("https://example.com$suffix").modelsEndpoint())
        }
    }

    @Test fun `候选只纳入普通好友和群聊`() {
        assertTrue(AiText.selectable("friend", 3, 0))
        assertTrue(AiText.selectable("123@chatroom", 0, 0))
        for ((id, type, flag) in listOf(Triple("gh_brand", 3, 0), Triple("verified", 3, 24), Triple("stranger", 2, 0),
                Triple("notifymessage", 3, 0), Triple("service@openim", 3, 0), Triple("bad@chatroom@chatroom", 3, 0))) {
            assertFalse(id, AiText.selectable(id, type, flag))
        }
    }

    @Test fun `群回复明确指定被提及问题且排除之后的聊天`() {
        val messages = listOf(AiMessage(1, 10, false, "alice:\n@我 问题"), AiMessage(2, 20, false, "bob:\n后续闲聊"))
        val input = AiText.replyInput(messages, AiReplyBatch(listOf(AiReplyTarget(1, 10, "alice", "@我 问题"))), true)
        assertTrue(input.contains("提问者 alice"))
        assertTrue(input.contains("问题"))
        assertFalse(input.contains("后续闲聊"))
    }

    @Test fun `今天与昨天按同一给定时刻取本地日期且不重复零点消息`() {
        val now = AiTimeRange.parse("2024-03-01 09:20")
        val today = AiTimeRange.today(now)
        val yesterday = AiTimeRange.yesterday(now)
        assertEquals(AiTimeRange.parse("2024-02-29 00:00"), yesterday.start)
        assertEquals(AiTimeRange.parse("2024-03-01 00:00"), today.start)
        assertEquals(today.start, yesterday.end + 1L)
        assertEquals(now, today.end)
    }

    @Test fun `聊天总结时间范围最长三十天并严格解析具体时间`() {
        val now = System.currentTimeMillis()
        AiTimeRange.recent(720, now).validate(now)
        assertTrue(runCatching { AiTimeRange(now - AiTimeRange.MAX_SPAN - 1, now).validate(now) }.isFailure)
        assertTrue(runCatching { AiTimeRange.recent(721, now).validate(now) }.isFailure)
        assertTrue(runCatching { AiTimeRange(now, now + 6000).validate(now) }.isFailure)
        assertTrue(runCatching { AiTimeRange(now, now - 1000).validate(now) }.isFailure)
        assertTrue(runCatching { AiTimeRange.parse("2026-02-30 12:30") }.isFailure)
        assertTrue(AiTimeRange.parse("2026-12-04 12:30") > 0)
    }

    @Test fun `系统服务对象不因带有好友位而成为可选对象`() {
        for (id in listOf("helper_entry", "message_fold", "conversationboxservice", "cardpackage", "lbsapp",
                "appbrandcustomerservicemsg", "service_officialaccounts", "pc_share", "findersayhisessionholder", "GH_service")) {
            assertFalse(id, AiText.selectable(id, 3, 0))
        }
        for (id in listOf("friend", "123@chatroom")) {
            for (type in listOf(3 or 8, 3 or 32)) assertFalse(AiText.selectable(id, type, 0))
            assertFalse(AiText.selectable(id, 3, 0, 1))
        }
    }

    @Test fun `回复要求空白用默认填写则完整替换`() {
        assertEquals(AiText.DEFAULT_REPLY_PROMPT, AiText.replyPrompt(" \n\t"))
        assertEquals("请用英文", AiText.replyPrompt(" 请用英文 "))
    }

    @Test fun `时间段总结不以字符上限丢掉早期消息`() {
        val now = System.currentTimeMillis()
        val range = AiTimeRange.recent(1, now)
        val rows = listOf(AiMessage(1, now - 1000, false, "x".repeat(32_000)), AiMessage(2, now, false, "最后的文字"))
        assertTrue(AiText.summaryInput(rows, range).contains("x".repeat(32_000)))
        val input = AiText.summaryInput(rows.map { it.copy(text = "问题${it.id}") }, range)
        assertTrue(input.contains("问题1") && input.contains("问题2") && input.contains(range.label()))
    }

    @Test fun `空时段或只有空白正文均给出明确的无消息错误`() {
        for (rows in listOf(emptyList(), listOf(AiMessage(1, 1, false, " \n\t")))) {
            val failure = runCatching { AiText.summaryInput(rows, AiTimeRange.recent(24)) }.exceptionOrNull()
            assertNotNull(failure)
            assertEquals("所选时间内没有可读取的文字消息", failure?.message)
        }
    }

    @Test fun `群背景使用发言者显示名时间与引用正文`() {
        val body = "alice:\n<appmsg><type>57</type><title>改到十点</title><refermsg><type>1</type><content>原定九点</content></refermsg></appmsg>"
        val input = AiText.replyInput(listOf(AiMessage(1, 1_800_000_000_000L, false, body, 49)),
                AiReplyBatch(listOf(AiReplyTarget(2, 1_800_000_001_000L, "bob", "几点集合"))), true,
                speaker = { "小林" }, name = { "阿宁" })
        assertTrue(input.contains("提问者 阿宁"))
        assertTrue(input.contains("小林：改到十点"))
        assertTrue(input.contains("原定九点"))
        assertFalse(AiTask.REPLY.instruction.contains("简短"))
    }
}
