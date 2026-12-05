package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiReplyOriginsTest {
    @Test fun `只标记当前账号会话的模块发送并识别重复入库`() {
        val origins = AiReplyOrigins()
        origins.sending("self", "friend") {
            assertTrue(origins.outgoing("self", "friend", 1))
            assertFalse(origins.outgoing("other", "friend", 2))
            assertFalse(origins.outgoing("self", "another", 3))
            assertFalse(origins.outgoing("self", "friend", 0))
        }
        assertTrue(origins.outgoing("self", "friend", 1))
        assertFalse(origins.outgoing("self", "friend", 4))
    }

    @Test fun `发送异常仍恢复手动发送识别`() {
        val origins = AiReplyOrigins()
        assertTrue(runCatching { origins.sending("self", "friend") { error("提交失败") } }.isFailure)
        assertFalse(origins.outgoing("self", "friend", 1))
    }

    @Test fun `超过五十个会话及五百一十二条回复仍保留身份`() {
        val origins = AiReplyOrigins()
        repeat(60) { conversation ->
            origins.sending("self", "friend$conversation") {
                for (id in 1L..700L) assertTrue(origins.outgoing("self", "friend$conversation", id))
            }
        }
        repeat(60) { assertEquals((1L..700L).toSet(), origins.ids("self", "friend$it")) }
        origins.clear()
        assertFalse(origins.outgoing("self", "friend0", 1))
        assertTrue(origins.ids("self", "friend0").isEmpty())
    }

    @Test fun `另一个线程的手动发送不继承自动身份`() {
        val origins = AiReplyOrigins()
        var other = true
        origins.sending("self", "friend") {
            Thread { other = origins.outgoing("self", "friend", 2) }.apply { start(); join() }
            assertTrue(origins.outgoing("self", "friend", 1))
        }
        assertFalse(other)
        assertEquals(setOf(1L), origins.ids("self", "friend"))
    }
}
