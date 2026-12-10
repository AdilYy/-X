package com.x.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.x.core.XLog
import java.io.ByteArrayOutputStream
import java.io.File

/** 聊天图片的本地定位与压缩。 */
internal object AiImageFiles {
    private const val TAG = "X/AI"
    private const val MAX_SOURCE = 24 * 1024 * 1024
    private const val MAX_SIDE = 1280
    private const val TARGET_BYTES = 1_200_000

    private val MD5 = Regex("(?i)(?:^|\\s)md5\\s*=\\s*[\"']([0-9a-f]{32})[\"']")
    private val ROOTS = arrayOf(
            "/data/data/com.tencent.mm/MicroMsg",
            "/data/user/0/com.tencent.mm/MicroMsg",
            "/data/user_de/0/com.tencent.mm/MicroMsg",
            "/storage/emulated/0/Android/data/com.tencent.mm/MicroMsg",
            "/storage/emulated/0/Android/media/com.tencent.mm/MicroMsg"
    )

    /**
     * 从消息 XML 取原图摘要。
     *
     * <p>引用消息里的原图 XML 是转义过的（`&lt;img … md5="…"&gt;`），先还原实体再匹配。</p>
     */
    fun digest(xml: String): String? {
        val plain = xml.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&")
        return MD5.find(plain)?.groupValues?.get(1)?.lowercase()
    }

    /** 按摘要找落盘文件，找不到返回 null。 */
    fun locate(md5: String?, mediaPath: String = "", resolve: (String) -> List<String> = { emptyList() }): File? =
            candidates(md5, mediaPath, resolve).firstOrNull { it.isFile && it.length() > 0L }

    fun read(md5: String?, mediaPath: String, resolve: (String) -> List<String>,
             cache: AiImageCache, check: () -> Unit): ByteArray? {
        for (file in candidates(md5, mediaPath, resolve)) {
            check()
            if (!file.isFile || file.length() <= 0L || file.length() > MAX_SOURCE) continue
            cache.read(file) { bytes(file) }?.let { return it }
        }
        return null
    }

    private fun candidates(md5: String?, mediaPath: String, resolve: (String) -> List<String>): Sequence<File> = sequence {
        if (mediaPath.isNotBlank()) {
            val direct = File(mediaPath)
            if (direct.isAbsolute) yield(direct)
            resolve(mediaPath).forEach { yield(File(it)) }
        }
        if (md5 == null || !md5.matches(Regex("(?i)[0-9a-f]{32}"))) return@sequence
        for (root in ROOTS) {
            for (account in File(root).listFiles().orEmpty()) {
                if (account.isDirectory) yieldAll(candidateFiles(account, md5))
            }
        }
    }.distinctBy { it.absolutePath }

    internal fun candidateFiles(account: File, md5: String): List<File> {
        require(md5.matches(Regex("(?i)[0-9a-f]{32}")))
        val first = md5.substring(0, 2)
        val second = md5.substring(2, 4)
        val names = listOf(md5, "$md5.jpg", "$md5.png", "hd_$md5", "hd_$md5.jpg", "th_$md5", "th_$md5.jpg")
        return names.map { name -> File(account, "image2/$first/$second/$name") } +
                listOf(File(account, "image/$md5.jpg"), File(account, "image/$md5.png"))
    }

    /** 读文件并按需缩到接口能接受的大小，读不出返回 null。 */
    fun bytes(file: File): ByteArray? = try {
        if (file.length() <= 0L || file.length() > MAX_SOURCE) null else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                val sample = sampleSize(bounds.outWidth, bounds.outHeight)
                val bitmap = BitmapFactory.decodeFile(file.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: return null
                compress(bitmap)
            }
        }
    } catch (error: Throwable) {
        XLog.w(TAG, "图片读取失败：${XLog.errorType(error)}")
        null
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        var long = maxOf(width, height)
        while (long / 2 >= MAX_SIDE) { sample *= 2; long /= 2 }
        return sample
    }

    private fun compress(bitmap: Bitmap): ByteArray {
        val longest = maxOf(bitmap.width, bitmap.height)
        val scaled = if (longest <= MAX_SIDE) bitmap else {
            val ratio = MAX_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1),
                    (bitmap.height * ratio).toInt().coerceAtLeast(1), true)
        }
        return try {
            var quality = 88
            var data = encode(scaled, quality)
            while (data.size > TARGET_BYTES && quality > 40) {
                quality -= 12
                data = encode(scaled, quality)
            }
            data
        } finally {
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
        }
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray =
            ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
                output.toByteArray()
            }
}
