package com.x.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.x.ai.AiSummaryStats

/** 总结报告的概况卡片、小时柱图与发言排行。 */
internal object AiReportCharts {
    private fun types(stats: AiSummaryStats): List<Pair<String, Long>> = stats.types()
    /** 消息类型列数与行数：4 项以上两列排布。 */
    private fun typeColumns(count: Int): Int = if (count >= 4) 2 else 1
    private fun typeRows(count: Int): Int = ((count + typeColumns(count) - 1) / typeColumns(count)).coerceAtLeast(1)
    fun height(stats: AiSummaryStats, width: Int): Int {
        val types = 68 + typeRows(types(stats).size) * 58
        val charts = if (width >= 1600) maxOf(410, rankHeight(stats, rankingWidth(width)))
                else 340 + 24 + rankHeight(stats, width.toFloat())
        return 120 + 24 + types + 24 + charts + 32
    }
    /** 排行卡的实际宽度：宽图与时段卡并排，窄图独占一行。 */
    private fun rankingWidth(width: Int): Float = if (width >= 1600) (width - 24) * .35f else width.toFloat()
    /** 排行列数随卡片宽度变化，窄图按单列排布。 */
    private fun rankColumns(width: Float): Int = if (width >= 720f) 2 else 1
    private fun rankHeight(stats: AiSummaryStats, width: Float): Int {
        val columns = rankColumns(width)
        val rows = ((stats.members.size + columns - 1) / columns).coerceAtLeast(1)
        return maxOf(180, 88 + rows * 58)
    }

    fun draw(canvas: Canvas, stats: AiSummaryStats, left: Float, top: Float, width: Int, colors: AiReportColors) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun card(x: Float, y: Float, w: Float, h: Float) {
            paint.color = colors.card
            canvas.drawRoundRect(x, y, x + w, y + h, 24f, 24f, paint)
        }
        fun label(value: String, x: Float, y: Float, size: Float = 24f, color: Int = colors.text, bold: Boolean = false,
                  align: Paint.Align = Paint.Align.LEFT) {
            text.textSize = size; text.color = color; text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; text.textAlign = align
            canvas.drawText(value, x, y - text.fontMetrics.ascent, text)
        }
        val overview = listOf("消息总数" to "${stats.messages}", "活跃发言者" to "${stats.participants}")
        val overviewWidth = (width - 16f) / 2
        overview.forEachIndexed { index, (title, value) ->
            val x = left + index * (overviewWidth + 16)
            card(x, top, overviewWidth, 120f)
            label(title, x + 24, top + 18, 22f, colors.secondary)
            label(value, x + 24, top + 52, 42f, colors.accent, true)
        }
        var y = top + 144
        val types = types(stats)
        val typeHeight = 68 + typeRows(types.size) * 58
        card(left, y, width.toFloat(), typeHeight.toFloat())
        label("消息类型", left + 28, y + 20, 26f, bold = true)
        val typeMaximum = (types.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
        val columns = typeColumns(types.size)
        val typeGap = 16f
        val typeColumnWidth = (width - 56f - (columns - 1) * typeGap) / columns
        types.forEachIndexed { index, (title, count) ->
            val x0 = left + 28 + (index % columns) * (typeColumnWidth + typeGap)
            val row = y + 70 + (index / columns) * 58
            label(title, x0, row, 21f)
            label("$count 条", x0 + typeColumnWidth, row, 19f, colors.secondary, align = Paint.Align.RIGHT)
            val filled = typeColumnWidth * (count.toDouble() / typeMaximum).toFloat()
            paint.color = colors.accent; paint.alpha = 35
            canvas.drawRoundRect(x0, row + 34, x0 + typeColumnWidth, row + 40, 3f, 3f, paint)
            paint.alpha = 255
            canvas.drawRoundRect(x0, row + 34, x0 + filled, row + 40, 3f, 3f, paint)
        }
        y += typeHeight + 24
        fun hours(x: Float, at: Float, w: Float, h: Float) {
            card(x, at, w, h)
            label("消息时段", x + 28, at + 22, 26f, bold = true)
            label("按每日小时累计 · 单位：条", x + 28, at + 60, 18f, colors.secondary)
            val plotLeft = x + 36
            val plotWidth = w - 72
            val baseline = at + h - 52
            val plotHeight = h - 168
            val maximum = stats.hours.maxOrNull()?.coerceAtLeast(1) ?: 1
            paint.color = colors.secondary; paint.alpha = 35; paint.strokeWidth = 1f
            for (index in 0..3) {
                val line = baseline - plotHeight * index / 3
                canvas.drawLine(plotLeft, line, plotLeft + plotWidth, line, paint)
            }
            paint.alpha = 255
            val slot = plotWidth / 24
            stats.hours.take(24).forEachIndexed { hour, count ->
                val center = plotLeft + slot * (hour + .5f)
                val barTop = baseline - plotHeight * (count.toDouble() / maximum).toFloat()
                paint.color = colors.accent
                if (count > 0) {
                    canvas.drawRoundRect(center - slot * .29f, barTop, center + slot * .29f, baseline, 5f, 5f, paint)
                    text.textSize = 20f
                    val value = count.toString()
                    val size = minOf(20f, 20f * slot * .94f / text.measureText(value).coerceAtLeast(1f))
                    label(value, center, barTop - size - 8, size, colors.text, align = Paint.Align.CENTER)
                }
            }
            listOf(0, 6, 12, 18, 24).forEach { hour ->
                label(hour.toString().padStart(2, '0'), plotLeft + plotWidth * hour / 24, baseline + 14, 20f, colors.secondary,
                        align = when (hour) { 0 -> Paint.Align.LEFT; 24 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER })
            }
        }
        fun ranking(x: Float, at: Float, w: Float, h: Float) {
            card(x, at, w, h)
            label("活跃发言者", x + 28, at + 22, 26f, bold = true)
            if (stats.members.isEmpty()) label("暂无已识别发言者", x + 28, at + 78, 22f, colors.secondary)
            val maximum = stats.members.firstOrNull()?.messages?.coerceAtLeast(1) ?: 1
            val rowHeight = 58f
            val columns = rankColumns(w)
            val columnWidth = (w - 48f) / columns
            stats.members.forEachIndexed { index, member ->
                val column = index % columns
                val rowIndex = index / columns
                val x0 = x + 28 + column * (columnWidth + 12)
                val row = at + 76 + rowIndex * rowHeight
                label("${index + 1}", x0, row, 22f, colors.accent, true)
                text.textSize = 19f; text.typeface = Typeface.DEFAULT
                val count = "${member.messages} 条"
                val name = TextUtils.ellipsize(member.name, text, (columnWidth - 65 - text.measureText(count)).coerceAtLeast(20f), TextUtils.TruncateAt.END).toString()
                label(name, x0 + 34, row, 19f)
                label(count, x0 + columnWidth, row, 17f, colors.secondary, align = Paint.Align.RIGHT)
                paint.color = colors.accent; paint.alpha = 35
                canvas.drawRoundRect(x0 + 34, row + 35, x0 + columnWidth, row + 41, 3f, 3f, paint)
                paint.alpha = 255
                canvas.drawRoundRect(x0 + 34, row + 35, x0 + 34 + (columnWidth - 34) * (member.messages.toDouble() / maximum).toFloat(), row + 41, 3f, 3f, paint)
            }
        }
        val rankWidth = rankingWidth(width)
        val rankCardHeight = rankHeight(stats, rankWidth).toFloat()
        if (width >= 1600) {
            val chartWidth = (width - 24) * .65f
            val chartHeight = maxOf(410f, rankCardHeight)
            hours(left, y, chartWidth, chartHeight)
            ranking(left + chartWidth + 24, y, width - chartWidth - 24, chartHeight)
        } else {
            hours(left, y, width.toFloat(), 340f)
            ranking(left, y + 364, rankWidth, rankCardHeight)
        }
    }
}
