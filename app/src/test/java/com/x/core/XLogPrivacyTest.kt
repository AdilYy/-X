package com.x.core

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class XLogPrivacyTest {
    private val messages = arrayListOf<String>()

    private fun capture() {
        XLog.setLevel(XLog.Level.INFO)
        XLog.setContentSamples(false)
        XLog.install { _, _, message, error ->
            assertNull(error)
            messages.add(message)
        }
    }

    @After fun reset() {
        XLog.setContentSamples(false)
        XLog.setVerbose(false)
        XLog.setLevel(XLog.Level.INFO)
        XLog.install { _, _, _, _ -> }
    }

    @Test fun `调试等级不隐式开启敏感采样且关闭时不求值`() {
        capture()
        XLog.setLevel(XLog.Level.DEBUG)
        XLog.setVerbose(true)
        XLog.sample("test") { error("不得求值") }
        assertTrue(messages.isEmpty())
    }

    @Test fun `显式采样有数量长度和单行限制且关闭立即生效`() {
        capture()
        XLog.setContentSamples(true)
        repeat(40) { XLog.sample("test") { "姓名\n金额\r" + "a".repeat(600) } }
        assertEquals(32, messages.size)
        assertTrue(messages.all { it.length <= 519 && '\n' !in it && '\r' !in it })
        XLog.setContentSamples(false)
        XLog.sample("test") { error("关闭后不得求值") }
    }

    @Test fun `普通异常日志不传递异常正文和嵌套原因`() {
        capture()
        XLog.e("test", "写入失败", IllegalStateException("正文与实名", Exception("金额")))
        assertEquals(1, messages.size)
        assertFalse(messages[0].contains("正文与实名"))
        assertFalse(messages[0].contains("金额"))
        assertTrue(messages[0].contains("Exception"))
    }
}
