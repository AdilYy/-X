package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiTextTest {
    @Test fun captionRequiresRequest() {
        assertTrue(AiText.wantsCaption("来首歌，附上歌词"))
        assertTrue(AiText.wantsCaption("画图并附上说明"))
        assertFalse(AiText.wantsCaption("画一只猫"))
        assertFalse(AiText.wantsCaption("画一只猫，不要附带文字"))
    }

    @Test fun `上下文按时间排序并保留消息编号`() {
        val input = listOf(AiMessage(2, 20, true, "第二条"), AiMessage(1, 10, false, "第一条"))
        assertEquals("[1] 对方：第一条\n[2] 我：第二条", AiText.transcript(input))
    }

    @Test fun `回复输入总长受限且优先保留较新消息`() {
        val background = (1..10).map { AiMessage(it.toLong(), it.toLong(), true, "第${it}条" + "旧".repeat(10_000)) }
        val question = "当前提问" + "文".repeat(20_000)
        val text = AiText.replyContext(background, AiReplyBatch(listOf(AiReplyTarget(11, 11, text = question))), false).render()
        assertTrue(text.length <= AiText.MAX_REPLY_INPUT_CHARS)
        assertTrue(text.contains("当前提问"))
        assertTrue(text.contains("第10条"))
        assertFalse(text.contains("第1条"))
        assertTrue(text.contains("…（已截断）"))
    }

    @Test fun `缩短背景保留发言顺序和本轮原话及附件编号`() {
        val history = listOf(AiMessage(4, 4, false, "未来消息"), AiMessage(2, 2, true, "十一点"),
                AiMessage(1, 1, true, "旧".repeat(1500)), AiMessage(2, 2, true, "重复行"))
        val plan = AiText.replyContext(history, AiReplyBatch(listOf(AiReplyTarget(3, 3, text = "改成十二点"))), false)
        val notes = listOf("附件图片 1 对应消息 3。")
        val full = plan.render(notes)
        val short = plan.render(notes, compact = true)
        assertTrue(full.indexOf("旧") in 0 until full.indexOf("十一点"))
        assertFalse(full.contains("未来消息") || full.contains("重复行"))
        assertFalse(short.contains("旧"))
        assertTrue(short.contains("十一点"))
        assertTrue(short.endsWith("改成十二点"))
        assertTrue(short.contains(notes.single()))
        assertEquals(full.substringAfter("十一点"), short.substringAfter("十一点"))
    }

    @Test fun `引用中的提及和配文要求不视为本次发言`() {
        val raw = "alice:\n<appmsg><type>57</type><title>画只猫</title><refermsg><type>1</type><content>@小明 附上说明</content></refermsg></appmsg>"
        val message = AiMessage(1, 1, false, raw, 49)
        assertEquals("画只猫", AiMessageContent.authoredText(message, true))
        val target = AiReplyTarget(1, 1, "alice", AiMessageContent.readable(message, true), 49, rawContent = raw)
        assertFalse(AiReplyBatch(listOf(target)).wantsCaption)
        assertTrue(AiReplyBatch(listOf(target.copy(rawContent = raw.replace("画只猫", "画只猫并附上说明")))).wantsCaption)
    }

    @Test fun `单条超长消息按单条上限截断`() {
        val huge = "开头" + "长".repeat(40_000) + "结尾"
        val text = AiText.replyContext(emptyList(), AiReplyBatch(listOf(AiReplyTarget(1, 1, text = huge))), false).render()
        assertTrue(text.length <= AiText.MAX_REPLY_INPUT_CHARS)
        assertTrue(text.contains("开头"))
        assertTrue(text.contains("…（已截断）"))
        assertFalse(text.contains("结尾"))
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
        val input = AiText.replyContext(messages, AiReplyBatch(listOf(AiReplyTarget(1, 10, "alice", "@我 问题"))), true).render()
        assertTrue(input.contains("提问者 alice"))
        assertTrue(input.contains("问题"))
        assertFalse(input.contains("后续闲聊"))
    }

    @Test fun `正文显式艾特机器人名称可识别且不误判相似名称`() {
        assertTrue(AiText.mentionsAny("@小X\u2005来首音乐", listOf("小X")))
        assertTrue(AiText.mentionsAny("来首音乐 @小X", listOf("小X")))
        assertTrue(AiText.mentionsAny("前面 @小X，来首音乐", listOf("小X")))
        assertTrue(AiText.mentionsAny("@小X", listOf("小X")))
        assertTrue(AiText.mentionsAny("@小X 来首音乐", listOf("", "  ", "小X")))
        assertFalse(AiText.mentionsAny("@小X同学 你好", listOf("小X")))
        assertFalse(AiText.mentionsAny("a@小X 你好", listOf("小X")))
        assertFalse(AiText.mentionsAny("@别人 来首音乐", listOf("小X")))
        assertFalse(AiText.mentionsAny("@小X 来首音乐", listOf("", "  ")))
        assertFalse(AiText.mentionsAny("来首音乐", listOf("小X")))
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
        val input = AiText.replyContext(listOf(AiMessage(1, 1_800_000_000_000L, false, body, 49)),
                AiReplyBatch(listOf(AiReplyTarget(2, 1_800_000_001_000L, "bob", "几点集合"))), true,
                speaker = { "小林" }, name = { "阿宁" }).render()
        assertTrue(input.contains("提问者 阿宁"))
        assertTrue(input.contains("小林：改到十点"))
        assertTrue(input.contains("原定九点"))
        assertFalse(AiTask.REPLY.instruction.contains("简短"))
    }

    @Test fun `自动回复清理常见Markdown标记并保留段落与代码`() {
        val raw = "### 周六安排\n\n**下午三点**开会，见 `会议室`。\n- 带上[议程](https://example.com/a)\n\n```kotlin\nval x = 1\n```\n正文"
        val text = AiText.chatStyle(raw)
        assertTrue(text.startsWith("周六安排"))
        assertTrue(text.contains("下午三点开会，见 会议室。"))
        assertTrue(text.contains("\n带上议程 https://example.com/a\n"))
        assertTrue(text.contains("val x = 1"))
        assertFalse(text.contains("**"))
        assertFalse(text.contains("`"))
        assertFalse(text.contains("###"))
        assertFalse(text.contains("```"))
        assertEquals("正常聊天\n第二行", AiText.chatStyle("正常聊天\n第二行"))
        assertEquals(AiCall.MEDIA_ONLY, AiText.chatStyle(AiCall.MEDIA_ONLY))
    }

    @Test fun `带媒体时不发送模型正文`() {
        assertEquals("", AiText.mediaBody(AiCall.MEDIA_ONLY, true))
        assertEquals("好的", AiText.mediaBody("好的", false))
        assertEquals("完整说明", AiText.mediaBody("完整说明", false))
        assertEquals("", AiText.mediaBody("好的，已生成", true))
        assertEquals("", AiText.mediaBody("图片已经生成好了，请查收", true))
        assertEquals("", AiText.mediaBody("第一行\n第二行\n第三行", true))
        val long = "这是一段完整的说明文字".repeat(6)
        assertEquals("", AiText.mediaBody(long, true))
        assertEquals("", AiText.mediaBody(AiCall.MEDIA_ONLY, false))
    }

    @Test fun `仅本轮明确要求时保留Markdown并以最后修正为准`() {
        val raw = "## 标题\n**正文**"
        val ask = AiReplyTarget(1, 1, text = "用 Markdown 输出")
        val correct = AiReplyTarget(2, 2, text = "还是用纯文本")
        assertEquals(raw, AiText.replyBody(raw, AiReplyBatch(listOf(ask))))
        assertEquals("标题\n正文", AiText.replyBody(raw, AiReplyBatch(listOf(ask, correct))))
        assertEquals("标题\n正文", AiText.replyBody(raw, AiReplyBatch(listOf(ask.copy(text = "不要用Markdown")))))
    }

    @Test fun `配文以最后明确要求为准`() {
        val ask = AiReplyTarget(1, 1, text = "画只猫，附上说明")
        val cancel = AiReplyTarget(2, 2, text = "改成只发图")
        val detail = AiReplyTarget(3, 3, text = "白色的猫")
        assertFalse(AiReplyBatch(listOf(ask, cancel, detail)).wantsCaption)
        assertTrue(AiReplyBatch(listOf(ask, detail)).wantsCaption)
        assertTrue(AiText.wantsCaption("不要文案，还是附上说明"))
        assertFalse(AiText.wantsCaption("来首歌附上歌词，不需要歌词了"))
    }
}
