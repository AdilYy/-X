package com.x.core

import java.io.File

/** 按时间与总容量清理模块写在应用缓存里的临时文件。 */
internal object CachePrune {

    fun run(directory: File, maxBytes: Long, maxAgeMillis: Long) {
        val children = directory.listFiles()?.sortedBy { it.lastModified() } ?: return
        val now = System.currentTimeMillis()
        var total = 0L
        val alive = ArrayList<File>(children.size)
        children.forEach { entry ->
            if (now - entry.lastModified() > maxAgeMillis) entry.remove()
            else { alive.add(entry); total += entry.bytes() }
        }
        for (entry in alive) {
            if (total <= maxBytes) break
            total -= entry.bytes()
            entry.remove()
        }
    }

    private fun File.bytes(): Long = if (isDirectory) walkTopDown().filter { it.isFile }.sumOf { it.length() } else length()

    private fun File.remove() { runCatching { deleteRecursively() } }
}
