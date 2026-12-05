package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiReportFlowTest {
    @Test fun `刚超过旧栏高的正文不产生仅一行末栏`() {
        val plan = AiReportFlow.plan(listOf(AiFlowSection(40, List(51) { 40 })), 2)
        assertEquals(2, plan.heights.size)
        assertTrue(plan.heights.max() - plan.heights.min() <= 80)
        assertTrue(plan.blocks.all { it.end - it.first >= 2 })
        assertEquals((0..50).toList(), plan.blocks.flatMap { (it.first until it.end).toList() })
    }

    @Test fun `长短段落混合仍保留全部行和先后次序`() {
        val input = listOf(3, 80, 1, 9, 2, 30).map { AiFlowSection(40, List(it) { 41 }) }
        val plan = AiReportFlow.plan(input, 3)
        assertEquals(3, plan.heights.size)
        input.forEachIndexed { index, section ->
            assertEquals(section.lines.indices.toList(), plan.blocks.filter { it.section == index }.flatMap { (it.first until it.end).toList() })
        }
        assertEquals(plan.blocks.sortedWith(compareBy<AiFlowBlock> { it.column }.thenBy { it.top }), plan.blocks)
        assertTrue(plan.heights.max() - plan.heights.min() < 250)
    }

    @Test fun `短报告保持单栏且空报告能显示统计区域`() {
        assertEquals(listOf(152), AiReportFlow.plan(listOf(AiFlowSection(40, listOf(40))), 1).heights)
        assertEquals(listOf(0), AiReportFlow.plan(emptyList(), 1).heights)
    }

    @Test fun `统计头部随宽度铺开时按像素预算减少栏数而不丢正文`() {
        val sections = listOf(AiFlowSection(40, List(51) { 40 }))
        val narrow = AiReportFlow.image(sections, 2, 3_500_000) { 1200 }
        assertEquals(1, narrow.plan.heights.size)
        assertTrue(narrow.width.toLong() * narrow.height <= 3_500_000)
        assertEquals((0..50).toList(), narrow.plan.blocks.flatMap { (it.first until it.end).toList() })
        assertEquals(2, AiReportFlow.image(sections, 2, 4_500_000) { 1200 }.plan.heights.size)
        assertThrows(IllegalStateException::class.java) { AiReportFlow.image(sections, 2, 1000) { 1200 } }
    }
}
