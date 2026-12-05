package com.x.ai

internal data class AiFlowSection(val heading: Int, val lines: List<Int>)
internal data class AiFlowBlock(val section: Int, val column: Int, val top: Int, val first: Int, val end: Int, val height: Int)
internal data class AiFlowPlan(val blocks: List<AiFlowBlock>, val heights: List<Int>)
internal data class AiFlowImage(val plan: AiFlowPlan, val width: Int, val height: Int)

/** 保持阅读顺序并按实际行高均衡的报告分栏。 */
internal object AiReportFlow {
    fun image(sections: List<AiFlowSection>, columns: Int, maxPixels: Long,
              columnWidth: Int = 880, gap: Int = 32, margin: Int = 48, extraHeight: (Int) -> Int): AiFlowImage {
        require(columns > 0 && maxPixels > 0)
        for (wanted in columns downTo 1) {
            val plan = plan(sections, wanted, gap)
            val width = margin * 2 + plan.heights.size * columnWidth + (plan.heights.size - 1) * gap
            val height = plan.heights.max() + extraHeight(width)
            if (width in 1..16384 && height in 1..16384 && width.toLong() * height <= maxPixels) return AiFlowImage(plan, width, height)
        }
        error("完整图片超出当前可用内存；文字结果已保留，可直接复制或发送")
    }

    fun plan(sections: List<AiFlowSection>, columns: Int, gap: Int = 32): AiFlowPlan {
        require(columns > 0 && gap >= 0 && sections.all { it.heading > 0 && it.lines.isNotEmpty() && it.lines.all { line -> line > 0 } })
        if (sections.isEmpty()) return AiFlowPlan(emptyList(), listOf(0))
        fun layout(limit: Int): AiFlowPlan? {
            val blocks = ArrayList<AiFlowBlock>()
            val heights = ArrayList<Int>()
            var top = 0
            var column = 0
            sections.forEachIndexed { index, section ->
                var first = 0
                while (first < section.lines.size) {
                    val overhead = section.heading + 72
                    val remaining = section.lines.size - first
                    val minimum = if (remaining <= 3) remaining else 2
                    val needed = overhead + section.lines.subList(first, first + minimum).sum()
                    if (top > 0 && limit - top < needed) {
                        heights.add(top - gap); top = 0; column++
                    }
                    if (limit - top < needed) return null
                    var end = first
                    var content = 0
                    while (end < section.lines.size && top + overhead + content + section.lines[end] <= limit) {
                        content += section.lines[end]; end++
                    }
                    if (section.lines.size - end == 1 && end - first > 2) { end--; content -= section.lines[end] }
                    val height = overhead + content
                    blocks.add(AiFlowBlock(index, column, top, first, end, height))
                    top += height + gap; first = end
                    if (first < section.lines.size) { heights.add(top - gap); top = 0; column++ }
                }
            }
            if (top > 0) heights.add(top - gap)
            return AiFlowPlan(blocks, heights)
        }
        var low = sections.maxOf { it.heading + 72 + it.lines.max() * minOf(3, it.lines.size) }
        var high = sections.sumOf { it.heading + 72 + it.lines.sum() + gap }.coerceAtLeast(low)
        while (low < high) {
            val middle = low + (high - low) / 2
            val candidate = layout(middle)
            if (candidate == null || candidate.heights.size > columns) low = middle + 1 else high = middle
        }
        return requireNotNull(layout(low))
    }
}
