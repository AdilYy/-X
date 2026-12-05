package com.x.feature

import com.x.config.XConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 撤回提示文案渲染。 */
object NoticeRenderer {

    /** 渲染提示文案。 */
    fun render(template: String, name: String, content: String, sendTime: Long,
               recallTime: Long, timeFormat: String): String {
        val text = fill(template, name, content, sendTime, recallTime, timeFormat)
        return text.ifEmpty {
            fill(XConfig.DEFAULT_ANTI_REVOKE_NOTICE_TEXT, name, content,
                    sendTime, recallTime, timeFormat)
        }
    }

    /** 替换占位符。 */
    private fun fill(template: String, name: String, content: String, sendTime: Long,
                     recallTime: Long, timeFormat: String): String =
            template
                    .replace("{name}", name)
                    .replace("{content}", content)
                    .replace("{sendTime}", formatTime(timeFormat, sendTime))
                    .replace("{recallTime}", formatTime(timeFormat, recallTime))
                    .trim()

    /** 格式化时间。 */
    fun formatTime(pattern: String, seconds: Long): String {
        if (seconds <= 0L) return ""
        val value = pattern.trim().ifEmpty { XConfig.DEFAULT_ANTI_REVOKE_TIME_FORMAT }
        val date = Date(seconds * 1000L)
        return try {
            SimpleDateFormat(value, Locale.getDefault()).format(date)
        } catch (_: IllegalArgumentException) {
            SimpleDateFormat(XConfig.DEFAULT_ANTI_REVOKE_TIME_FORMAT, Locale.getDefault()).format(date)
        }
    }

    /** 日志摘要。 */
    fun brief(content: String): String {
        if (content.isEmpty()) return "空"
        if (content[0] == '<') return "XML ${content.length} 字"
        val flat = content.replace(Regex("\\s+"), " ")
        val shown = if (flat.length > 20) flat.substring(0, 20) + "…" else flat
        return "长度 ${content.length}，「$shown」"
    }
}
