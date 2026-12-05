package com.x.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.x.ai.AiSummaryDocument
import com.x.ai.AiFlowSection
import com.x.ai.AiReportFlow
import java.io.File
import java.util.UUID

internal data class AiReportColors(val background: Int, val card: Int, val text: Int, val secondary: Int, val accent: Int)
internal data class AiReportImageFile(val file: File, val width: Int, val height: Int,
                                    val columnHeights: List<Int> = emptyList(), val pixelBudget: Long = 0)

/** 将完整总结排成单张多栏宽图并保存。 */
internal object AiReportImage {
    private const val COLUMN = 880
    private const val GAP = 32
    private const val MARGIN = 48
    private data class Section(val title: StaticLayout, val body: StaticLayout)

    fun generate(context: Context, document: AiSummaryDocument, colors: AiReportColors, check: () -> Unit): AiReportImageFile {
        fun layout(value: String, width: Int, size: Float, color: Int, bold: Boolean = false): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            return StaticLayout.Builder.obtain(value, 0, value.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false).setLineSpacing(6f, 1.12f).build()
        }
        val sections = document.sections.map { section ->
            check()
            Section(layout(section.title, COLUMN - 64, 34f, colors.accent, true), layout(section.body, COLUMN - 64, 30f, colors.text))
        }
        val measured = sections.map { section -> AiFlowSection(section.title.height,
                (0 until section.body.lineCount).map { section.body.getLineBottom(it) - section.body.getLineTop(it) }) }
        val total = measured.sumOf { it.heading + 72 + it.lines.sum() + GAP }
        val wanted = if (total <= 1500) 1 else ((total + 1599) / 1600).coerceIn(2, 8)
        val maxPixels = minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 24)
        val selected = AiReportFlow.image(measured, wanted, maxPixels, COLUMN, GAP, MARGIN) { width ->
            check()
            92 + layout(document.title, width - MARGIN * 2, 48f, colors.text, true).height +
                    layout(document.subtitle, width - MARGIN * 2, 26f, colors.secondary).height + MARGIN +
                    (document.stats?.let { AiReportCharts.height(it, width - MARGIN * 2) } ?: 0)
        }
        val plan = selected.plan
        val width = selected.width
        val title = layout(document.title, width - MARGIN * 2, 48f, colors.text, true)
        val subtitle = layout(document.subtitle, width - MARGIN * 2, 26f, colors.secondary)
        val header = 92 + title.height + subtitle.height
        val statsHeight = document.stats?.let { AiReportCharts.height(it, width - MARGIN * 2) } ?: 0
        val height = selected.height
        check()
        val directory = File(context.cacheDir, "x-summary-images").apply { check(mkdirs() || isDirectory) { "图片缓存无法创建" } }
        val file = File(directory, "${UUID.randomUUID()}.png")
        var bitmap: Bitmap? = null
        try {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(colors.background)
            fun draw(value: StaticLayout, x: Float, y: Float) { canvas.save(); canvas.translate(x, y); value.draw(canvas); canvas.restore() }
            draw(title, MARGIN.toFloat(), 40f)
            draw(subtitle, MARGIN.toFloat(), 60f + title.height)
            document.stats?.let { AiReportCharts.draw(canvas, it, MARGIN.toFloat(), header.toFloat(), width - MARGIN * 2, colors) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.card }
            for (block in plan.blocks) {
                check()
                val section = sections[block.section]
                val x = (MARGIN + block.column * (COLUMN + GAP)).toFloat()
                val y = (header + statsHeight + block.top).toFloat()
                canvas.drawRoundRect(x, y, x + COLUMN, y + block.height, 24f, 24f, paint)
                draw(section.title, x + 32, y + 24)
                val textTop = y + 48 + section.title.height
                canvas.save()
                canvas.clipRect(x + 32, textTop, x + COLUMN - 32, textTop + section.body.getLineBottom(block.end - 1) - section.body.getLineTop(block.first))
                draw(section.body, x + 32, textTop - section.body.getLineTop(block.first))
                canvas.restore()
            }
            check()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "图片编码失败" } }
            check()
            return AiReportImageFile(file, width, height, plan.heights, maxPixels)
        } catch (error: Throwable) {
            file.delete()
            if (error is OutOfMemoryError) throw IllegalStateException("图片内存不足，文字结果已保留", error)
            throw error
        } finally { bitmap?.recycle() }
    }

    fun saveToAlbum(context: Context, image: AiReportImageFile, check: () -> Unit) {
        require(Build.VERSION.SDK_INT >= 29) { "请使用文件选择器保存图片" }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "聊天总结-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ChatSummaries")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        check()
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "图片无法保存" }
        try {
            requireNotNull(resolver.openOutputStream(uri)).use { output -> image.file.inputStream().use { it.copyTo(output) } }
            check()
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1) { "图片保存未完成" }
        } catch (error: Throwable) { resolver.delete(uri, null, null); throw error }
    }
}
