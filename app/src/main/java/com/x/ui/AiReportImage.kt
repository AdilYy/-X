package com.x.ui

import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.graphics.toArgb
import com.x.ai.AiSummaryDocument
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.ThemeController
import java.io.File
import java.util.UUID

internal data class AiReportColors(val background: Int, val card: Int, val text: Int, val secondary: Int, val accent: Int)
internal data class AiReportImageFile(val file: File, val width: Int, val height: Int,
                                    val columnHeights: List<Int> = emptyList(), val pixelBudget: Long = 0)

/** 按主题配置和系统夜间模式取总结图片配色。 */
internal fun reportColors(context: Context, theme: String?): AiReportColors {
    val mode = ThemeMode.from(theme)
    val controller = ThemeController(colorSchemeMode = when (mode) {
        ThemeMode.SYSTEM -> ColorSchemeMode.System
        ThemeMode.LIGHT -> ColorSchemeMode.Light
        ThemeMode.DARK -> ColorSchemeMode.Dark
    })
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
    }
    val colors = if (dark) controller.darkColors else controller.lightColors
    return AiReportColors(colors.surface.toArgb(), colors.surfaceContainer.toArgb(), colors.onSurface.toArgb(),
            colors.onSurfaceVariantSummary.toArgb(), colors.primary.toArgb())
}

/** 将结构化总结排成双栏长图并保存。 */
internal object AiReportImage {
    fun generate(context: Context, document: AiSummaryDocument, colors: AiReportColors, check: () -> Unit): AiReportImageFile {
        check()
        val poster = AiReportPoster.build(document, colors)
        val width = poster.width
        val height = poster.height
        val maxPixels = minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 24)
        check(width.toLong() * height <= maxPixels) { "图片超出单张尺寸上限，请缩短总结时段" }
        val directory = File(context.cacheDir, "x-summary-images").apply { check(mkdirs() || isDirectory) { "图片缓存无法创建" } }
        val file = File(directory, "${UUID.randomUUID()}.png")
        var bitmap: Bitmap? = null
        try {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            check()
            poster.draw(canvas)
            check()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "图片编码失败" } }
            check()
            return AiReportImageFile(file, width, height, listOf(height), maxPixels)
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
