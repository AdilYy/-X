package com.x.ui

import org.junit.Assert.*
import org.junit.Test

class AiProgressTest {
    @Test fun `summary progress advances by read chunk and merge stages`() {
        val reading = AiProgress.fraction("已读取 1,024 条")
        val chunk = AiProgress.fraction("正在整理第 1/5 段")
        val chunksDone = AiProgress.fraction("已整理 5/5 段")
        val merging = AiProgress.fraction("正在合并第 1/2 组")
        val final = AiProgress.fraction("正在生成最终总结，等待模型返回")
        val layout = AiProgress.fraction("正在排版")
        assertTrue(reading in 0.04f..0.20f)
        assertTrue(chunk >= reading)
        assertTrue(chunksDone > chunk)
        assertTrue(merging >= chunksDone)
        assertTrue(final > merging)
        assertTrue(layout > final)
        assertTrue(layout < 1f)
    }

    @Test fun `分段进度按已完成段数平均推进`() {
        val values = (1..5).map { AiProgress.fraction("已整理 $it/5 段") }
        assertEquals(values.sorted(), values)
        assertTrue(values.last() - values.first() > 0.5f)
        assertTrue(values.zipWithNext().all { (a, b) -> b - a < 0.15f })
        assertTrue(AiProgress.fraction("正在整理第 1/5 段") < AiProgress.fraction("正在整理第 2/5 段"))
    }

    @Test fun `request stages do not outrun the final stage`() {
        val final = AiProgress.fraction("正在生成总结，等待模型返回")
        assertTrue(AiProgress.fraction("已发送请求，等待模型响应") <= final)
        assertTrue(AiProgress.fraction("模型已响应，正在接收正文") <= final)
        assertEquals("请求已发出，正在等待模型返回正文。", AiProgress.hint("已发送请求，等待模型响应"))
    }
}
