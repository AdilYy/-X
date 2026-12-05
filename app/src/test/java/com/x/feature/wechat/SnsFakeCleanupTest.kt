package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class SnsFakeCleanupTest {
    @Test fun `无源数据或解析失败不清账本`() {
        assertFalse(SnsFakeCleanup.clear(null, { error("merge") }, { error("write") }, { error("save") }))
        assertFalse(SnsFakeCleanup.clear(byteArrayOf(1), { null }, { error("write") }, { error("save") }))
    }

    @Test fun `存储失败保留账本后续可重试`() {
        var saved = false
        assertFalse(SnsFakeCleanup.clear(byteArrayOf(1), { it }, { false }, { saved = true; true }))
        assertFalse(saved)
        assertTrue(SnsFakeCleanup.clear(byteArrayOf(1), { it }, { true }, { saved = true; true }))
        assertTrue(saved)
    }

    @Test fun `写入和账本都确认才返回成功`() {
        val order = arrayListOf<String>()
        assertFalse(SnsFakeCleanup.clear(byteArrayOf(1), { order.add("merge"); it },
                { order.add("write"); true }, { order.add("save"); false }))
        assertEquals(listOf("merge", "write", "save"), order)
    }
}
