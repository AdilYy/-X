package com.x.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 适配结论逐行事实的持久化格式。 */
class AdaptationFactsTest {

    @Test
    fun roundTripKeepsRowsAndOrder() {
        val facts = AdaptationFacts(
                listOf(
                        AdaptationFacts.Row("微信", "8.0.80"),
                        AdaptationFacts.Row("功能安装", "已装 23 / 降级 1 / 关闭 3 / 失败 0")
                )
        )
        assertEquals(facts, AdaptationFacts.decode(facts.encode()))
    }

    @Test
    fun roundTripKeepsSeparatorsInsideValues() {
        val facts = AdaptationFacts(listOf(AdaptationFacts.Row("解析目标", "a\tb\nc")))
        assertEquals(facts, AdaptationFacts.decode(facts.encode()))
    }

    @Test
    fun roundTripKeepsFeatureInterfaceFacts() {
        val facts = AdaptationFacts(
                listOf(
                        AdaptationFacts.Row(
                                "功能 · 消息时间",
                                "已开启；接口：消息时间入口 [message_time] · 命中"
                        )
                )
        )
        val decoded = AdaptationFacts.decode(facts.encode())
        assertEquals(facts, decoded)
        assertTrue(decoded.rows.single().value.contains("message_time"))
    }

    @Test
    fun decodeSkipsBrokenLines() {
        val decoded = AdaptationFacts.decode("标题\t值\n没有制表符\n模块版本\tv1.0.0")
        assertEquals(listOf("标题", "模块版本"), decoded.rows.map { it.title })
    }

    @Test
    fun emptyTextDecodesToEmpty() {
        assertTrue(AdaptationFacts.decode("").rows.isEmpty())
        assertTrue(AdaptationFacts.EMPTY.encode().isEmpty())
    }
}
