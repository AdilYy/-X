package com.x.ai

import java.io.File

/** 按源文件版本复用已压缩的图片，保留有限内存。 */
internal class AiImageCache(private val maxBytes: Int = 8 * 1024 * 1024) {
    private data class Key(val path: String, val size: Long, val modified: Long)
    private val entries = LinkedHashMap<Key, ByteArray>(16, 0.75f, true)
    private var size = 0

    fun read(file: File, decode: () -> ByteArray?): ByteArray? {
        val key = Key(file.absolutePath, file.length(), file.lastModified())
        synchronized(this) { entries[key]?.let { return it } }
        val bytes = decode() ?: return null
        if (bytes.size > maxBytes) return bytes
        synchronized(this) {
            val iterator = entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key.path == key.path) { size -= entry.value.size; iterator.remove() }
            }
            entries[key] = bytes
            size += bytes.size
            val oldest = entries.iterator()
            while (size > maxBytes && oldest.hasNext()) {
                size -= oldest.next().value.size
                oldest.remove()
            }
        }
        return bytes
    }

    @Synchronized fun clear() { entries.clear(); size = 0 }
}
