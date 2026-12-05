package com.x.host

import com.x.config.XConfig
import java.io.File

/**
 * 应用创建之前读宿主配置。
 *
 * 这个时机还没有可用的 Context，只能直接读 SharedPreferences 落盘的 XML；
 * 早期钩子靠它判断开关是否打开、上一次解析出的方法描述符是什么。
 */
internal object EarlyPrefs {

    private const val PREFS_FILE = XConfig.PREFS_NAME + ".xml"

    /** 读整份配置 XML，两个候选目录都没有时返回 null。 */
    @android.annotation.SuppressLint("SdCardPath")
    fun read(packageName: String): String? {
        val dirs = listOf(
                "/data/data/$packageName/shared_prefs/",
                "/data/user/0/$packageName/shared_prefs/"
        )
        for (dir in dirs) {
            val file = File(dir + PREFS_FILE)
            if (!file.isFile) continue
            try {
                return file.readText()
            } catch (_: Throwable) {
            }
        }
        return null
    }

    /** 布尔键是否为 true。 */
    fun flag(xml: String, key: String, default: Boolean = false): Boolean {
        val tag = Regex("<boolean\\b[^>]*\\bname=\"${Regex.escape(key)}\"[^>]*>")
                .find(xml)?.value ?: return default
        return when (Regex("\\bvalue=\"(true|false)\"").find(tag)?.groupValues?.get(1)) {
            "true" -> true
            "false" -> false
            else -> false
        }
    }

    /** 字符串键的值，未写入时返回 null。 */
    fun string(xml: String, key: String): String? {
        val match = Regex("<string\\b[^>]*\\bname=\"${Regex.escape(key)}\"[^>]*>([\\s\\S]*?)</string>")
                .find(xml) ?: return null
        return unescape(match.groupValues[1])
    }

    /** SharedPreferences 的 XML 会把 `&gt;` 之类转义，读原文必须还原。 */
    private fun unescape(value: String): String = value
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
}
