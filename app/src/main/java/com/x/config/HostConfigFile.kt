package com.x.config

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File

/** 子进程的定时配置快照。 */
internal class HostConfigSnapshot(
        private val read: () -> Map<String, *>?,
        private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private var expires = Long.MIN_VALUE
    private var values: Map<String, *>? = null
    @Synchronized fun read(): Map<String, *>? {
        val now = clock()
        if (now >= expires) {
            runCatching(read).getOrNull()?.let { values = it.toMap() }
            expires = now + 1000L
        }
        return values
    }
}

/** 宿主落盘 XML 中的用户配置。 */
internal object HostConfigFile {
    fun read(file: File): Map<String, *>? {
        if (!file.isFile || file.length() > 2 * 1024 * 1024) return null
        return file.inputStream().use { input ->
            val parser = Xml.newPullParser()
            parser.setInput(input, "UTF-8")
            val values = LinkedHashMap<String, Any>()
            var root = false
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                if (parser.depth == 1) { check(parser.name == "map"); root = true; continue }
                if (parser.depth != 2) continue
                val key = parser.getAttributeValue(null, "name") ?: continue
                when (parser.name) {
                    "boolean" -> parser.getAttributeValue(null, "value")?.toBooleanStrictOrNull()?.let { values[key] = it }
                    "string" -> values[key] = parser.nextText()
                }
            }
            check(root)
            values
        }
    }
}
