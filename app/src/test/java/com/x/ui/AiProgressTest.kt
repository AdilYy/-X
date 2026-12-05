package com.x.ui

import org.junit.Assert.*
import org.junit.Test

class AiProgressTest {
    @Test fun `summary progress advances by database and chunk stages and stays below complete until result`() {
        val reading = AiProgress.fraction("已读取 1024 条消息，正在整理")
        val chunk = AiProgress.fraction("已整理 2 个片段，继续处理")
        val final = AiProgress.fraction("全部片段已整理，正在生成最终总结")
        val layout = AiProgress.fraction("正在排版")
        assertTrue(reading > 0f)
        assertTrue(chunk > reading)
        assertTrue(final > chunk)
        assertTrue(layout > final)
        assertTrue(layout < 1f)
    }
}
