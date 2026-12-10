package com.x.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.json.JSONObject
import java.io.File
import kotlin.system.exitProcess

/** 虚构图片的文件读取、压缩与缓存检查。 */
internal object AiImageProbe {
    @JvmStatic fun main(args: Array<String>) {
        val directory = File(args.single()).apply { check(mkdirs() || isDirectory) }
        val source = File(directory, "synthetic.png")
        val corrupt = File(directory, "corrupt-image")
        try {
            val bitmap = Bitmap.createBitmap(2560, 1280, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.rgb(64, 128, 192))
                source.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
            corrupt.writeBytes(byteArrayOf(1, 2, 3))
            val cache = AiImageCache()
            var resolves = 0
            val resolve: (String) -> List<String> = { resolves++; listOf(source.absolutePath) }
            val started = System.nanoTime()
            val bytes = requireNotNull(AiImageFiles.read(null, corrupt.absolutePath, resolve, cache) {})
            val firstMs = (System.nanoTime() - started) / 1_000_000
            val repeated = requireNotNull(AiImageFiles.read(null, corrupt.absolutePath, resolve, cache) {})
            check(bytes === repeated)
            val decoded = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            val width = decoded.width
            val height = decoded.height
            try { check(width == 1280 && height == 640 && bytes.size < 1_200_000) }
            finally { decoded.recycle() }
            println(JSONObject().put("ok", true).put("synthetic", true).put("width", width).put("height", height)
                    .put("jpegBytes", bytes.size).put("firstMs", firstMs).put("cachedBytesReused", true)
                    .put("resolves", resolves).put("modelCalled", false).put("chatSent", false))
            exitProcess(0)
        } catch (error: Throwable) {
            println(JSONObject().put("ok", false).put("error", error.javaClass.simpleName))
            exitProcess(1)
        }
    }
}
