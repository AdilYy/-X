package com.x.feature.wechat

import android.content.Context
import android.media.MediaScannerConnection
import com.x.core.Reflect
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 媒体落盘。 */
object MediaSave {

    /** 模块媒体根目录。 */
    @Suppress("DEPRECATION")
    fun root(context: Context): File {
        val base = try {
            context.getExternalMediaDirs().firstOrNull { it != null }
        } catch (_: Throwable) {
            null
        }
        val fallback = File("/storage/emulated/0/Android/media/${context.packageName}")
        return File(base ?: fallback, "X")
    }

    /** 构造模块媒体目录下的目标文件。 */
    fun target(context: Context, category: String, ext: String): File? {
        val dir = File(root(context), category)
        if (!dir.exists() && !dir.mkdirs()) return null
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.getDefault()).format(Date())
        return File(dir, "X_${category.lowercase()}_$stamp.$ext")
    }

    /** 保存字节到模块目录。 */
    fun save(context: Context, category: String, bytes: ByteArray, ext: String): File? {
        val file = target(context, category, ext) ?: return null
        return try {
            file.writeBytes(bytes)
            scan(context, file, ext)
            file
        } catch (_: Throwable) {
            null
        }
    }

    /** 通知媒体库。 */
    fun scan(context: Context, file: File, ext: String) {
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime(ext)), null)
    }

    /** 是否已是 MP3。 */
    fun isMp3(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 && String(bytes, 0, 3) == "ID3") return true
        return bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF &&
                (bytes[1].toInt() and 0xE0) == 0xE0
    }

    /** 按文件头判扩展名。 */
    fun extOf(bytes: ByteArray): String = when {
        startsWith(bytes, "GIF87a") || startsWith(bytes, "GIF89a") -> "gif"
        startsWith(bytes, byteArrayOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte())) -> "png"
        startsWith(bytes, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) -> "jpg"
        bytes.size >= 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP" -> "webp"
        bytes.size >= 3 && String(bytes, 0, 3) == "ID3" -> "mp3"
        else -> "bin"
    }

    /** 是否已是常见图片或音频。 */
    fun isPlain(bytes: ByteArray): Boolean = extOf(bytes) != "bin"

    /** 调用宿主 WXAM 转 GIF。 */
    fun decodeWxam(bytes: ByteArray, loader: ClassLoader): ByteArray? {
        val clazz = Reflect.classOf("com.tencent.mm.plugin.gif.MMWXGFJNI", loader) ?: return null
        val method = Reflect.allMethods(clazz).firstOrNull {
            it.name == "nativeWxamToGif" &&
                    it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == ByteArray::class.java
        } ?: return null
        return Reflect.invoke(null, method, bytes) as? ByteArray
    }

    private fun mime(ext: String): String = when (ext) {
        "gif" -> "image/gif"
        "png" -> "image/png"
        "jpg" -> "image/jpeg"
        "webp" -> "image/webp"
        "mp3" -> "audio/mpeg"
        else -> "application/octet-stream"
    }

    private fun startsWith(bytes: ByteArray, prefix: String): Boolean =
            startsWith(bytes, prefix.toByteArray(Charsets.US_ASCII))

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (index in prefix.indices) {
            if (bytes[index] != prefix[index]) return false
        }
        return true
    }
}
