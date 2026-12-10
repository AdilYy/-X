package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiPseudoCallsTest {
    private val sample = """
        <｜DSML｜ calls>
        <｜DSML｜ invoke name="read_url">
        <｜DSML｜ parameter name="url" string="true">https://datacenter-web.eastmoney.com/api/data/v1/get?reportName=RPT_DAILYBILLBOARD_DETAILSNEW&pageNumber=2</｜DSML｜ parameter>
        </｜DSML｜ invoke>
        <｜DSML｜ invoke name="read_url">
        <｜DSML｜ parameter name="url" string="true">https://example.com/a?x=1&amp;y=2</｜DSML｜ parameter>
        </｜DSML｜ invoke>
        </｜DSML｜ calls>
    """.trimIndent()

    @Test
    fun parseReturnsEveryInvoke() {
        val calls = AiPseudoCalls.parse(sample)
        assertEquals(listOf("read_url", "read_url"), calls.map { it.first })
        assertTrue(calls[0].second.contains("RPT_DAILYBILLBOARD_DETAILSNEW"))
        assertTrue(calls[1].second.contains("x=1&y=2"))
    }

    @Test
    fun stripRemovesWholeBlock() {
        assertEquals("", AiPseudoCalls.strip(sample))
        assertEquals("我查一下。", AiPseudoCalls.strip("我查一下。\n$sample"))
        assertEquals("稍等", AiPseudoCalls.strip("$sample\n稍等"))
    }

    @Test
    fun plainTextKept() {
        val text = "今天杭州小雨 9 / 7℃。"
        assertEquals(text, AiPseudoCalls.strip(text))
        assertTrue(AiPseudoCalls.parse(text).isEmpty())
    }
}
