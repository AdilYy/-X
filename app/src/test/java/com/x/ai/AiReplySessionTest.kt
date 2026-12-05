package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiReplySessionTest {
    @Test fun `冷启动和重新登录都忽略两分钟内的补收消息`() {
        var now = 1_000_100L
        val session = AiReplySession { now }
        session.update("self", false, true)
        assertFalse(session.accepts("self", "friend", now))
        session.update("self", true, true)
        assertFalse(session.accepts("self", "friend", now - 1000))
        assertFalse(session.accepts("self", "friend", 1_000_000))
        assertTrue(session.accepts("self", "friend", 1_000_101))
        assertTrue(session.accepts("self", "friend", 1_001_000))
        now += 20_000
        session.update("self", false, true)
        assertFalse(session.active("self"))
        session.update("self", true, true)
        assertFalse(session.accepts("self", "friend", now - 1000))
        assertTrue(session.accepts("self", "friend", 1_021_000))
    }

    @Test fun `关闭再打开不补回复关闭期间消息且普通就绪检查不移动边界`() {
        var now = 1_000_000L
        val session = AiReplySession { now }
        session.update("self", true, true)
        now += 10_000
        assertFalse(session.update("self", true, true))
        assertTrue(session.accepts("self", "friend", 1_005_000))
        session.update("self", true, false)
        now += 10_000
        session.update("self", true, true)
        assertFalse(session.accepts("self", "friend", 1_015_000))
        assertTrue(session.accepts("self", "friend", 1_021_000))
    }

    @Test fun `会话重开清空仅更新该会话而切号使旧账号失效`() {
        var now = 1_000_000L
        val session = AiReplySession { now }
        session.update("self", true, true)
        now += 10_000
        session.restart("alice")
        assertFalse(session.accepts("self", "alice", 1_005_000))
        assertTrue(session.accepts("self", "bob", 1_005_000))
        session.update("other", true, true)
        assertFalse(session.active("self"))
        assertFalse(session.accepts("other", "alice", 1_005_000))
    }
}
