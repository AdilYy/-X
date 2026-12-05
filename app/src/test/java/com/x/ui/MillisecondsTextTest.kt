package com.x.ui

import com.x.ui.components.millisecondsHint
import org.junit.Assert.*
import org.junit.Test

class MillisecondsTextTest {
    @Test fun `毫秒精确换秒并支持最大整数和非法输入`() {
        assertEquals("1500 毫秒 = 1.5 秒", millisecondsHint("1500"))
        assertEquals("1 毫秒 = 0.001 秒", millisecondsHint("1"))
        assertEquals("9223372036854775807 毫秒 = 9223372036854775.807 秒", millisecondsHint(Long.MAX_VALUE.toString()))
        assertTrue(millisecondsHint("0")!!.contains("不添加延迟"))
        assertNull(millisecondsHint("-1")); assertNull(millisecondsHint("1.5")); assertNull(millisecondsHint(""))
    }
}
