package com.x.compat.qq

import org.junit.Assert.*
import org.junit.Test

class QqMessageMatchTest {
    @Test fun `只接受同会话同类型及精确非零坐标`() {
        val expected = QqMessageMatch("peer", 2, 8, 12)
        assertTrue(expected.matches(expected))
        assertFalse(expected.matches(expected.copy(peer = "other")))
        assertFalse(expected.matches(expected.copy(chatType = 1)))
        assertFalse(expected.matches(expected.copy(id = 9)))
        assertFalse(expected.matches(expected.copy(seq = 11)))
        assertFalse(expected.copy(id = 0, seq = 0).matches(expected))
    }

}
