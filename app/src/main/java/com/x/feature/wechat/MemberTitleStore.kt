package com.x.feature.wechat

import android.graphics.Color
import android.content.SharedPreferences

/** 群员头衔与配色存储。 */
class MemberTitleStore(private val prefs: SharedPreferences) {

    fun customTitle(roomId: String?, wxid: String?): String =
            cleanTitle(prefs.getString(CUSTOM_TITLE_PREFIX + key(roomId, wxid), ""))

    fun customColorSpec(roomId: String?, wxid: String?): ColorSpec? =
            parseColorSpec(prefs.getString(CUSTOM_COLOR_PREFIX + key(roomId, wxid), ""))

    fun saveCustom(roomId: String?, wxid: String?, title: String?, color: String?) {
        val k = key(roomId, wxid)
        if (k.isEmpty()) return
        prefs.edit()
                .putString(CUSTOM_TITLE_PREFIX + k, cleanTitle(title))
                .putString(CUSTOM_COLOR_PREFIX + k, cleanColorSpec(color))
                .apply()
    }

    fun clearCustom(roomId: String?, wxid: String?) {
        val k = key(roomId, wxid)
        if (k.isEmpty()) return
        prefs.edit()
                .remove(CUSTOM_TITLE_PREFIX + k)
                .remove(CUSTOM_COLOR_PREFIX + k)
                .apply()
    }

    private fun key(roomId: String?, wxid: String?): String {
        val room = roomId?.trim().orEmpty()
        val member = wxid?.trim().orEmpty()
        if (room.isEmpty() || member.isEmpty()) return ""
        return room + "_" + member
    }

    companion object {

        const val CUSTOM_TITLE_PREFIX = "member_title_"
        const val CUSTOM_COLOR_PREFIX = "member_title_color_"

        const val DEFAULT_MEMBER_COLOR = "#64748B"

        fun cleanTitle(value: String?): String =
                value.orEmpty()
                        .replace('\n', ' ')
                        .replace('\r', ' ')
                        .replace('\t', ' ')
                        .trim()
                        .take(8)

        fun cleanColor(value: String?): String {
            val raw = value?.trim().orEmpty()
            if (raw.isEmpty()) return ""
            val normalized = if (raw.startsWith("#")) raw else "#$raw"
            val hex = normalized.substring(1)
            return if ((hex.length == 6 || hex.length == 8) &&
                    hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            ) "#${hex.uppercase()}" else ""
        }

        fun cleanColorSpec(value: String?): String {
            val raw = value?.trim().orEmpty()
            if (raw.isEmpty()) return ""
            val parts = raw.split(',', '-', '，').map(::cleanColor)
            if (parts.isEmpty() || parts.size > 2 || parts.any(String::isEmpty)) return ""
            return parts.distinct().joinToString(",")
        }

        fun parseColor(value: String?): Int? {
            val color = cleanColor(value)
            return if (color.isEmpty()) null else runCatching { Color.parseColor(color) }.getOrNull()
        }

        fun parseColorSpec(value: String?): ColorSpec? {
            val cleaned = cleanColorSpec(value)
            if (cleaned.isEmpty()) return null
            val colors = cleaned.split(',').mapNotNull(::parseColor).take(2)
            return if (colors.isEmpty()) null else ColorSpec.solid(colors.first())
        }
    }

    /** 头衔颜色，目前按单色使用。 */
    data class ColorSpec(val color: Int) {
        companion object {
            fun solid(color: Int): ColorSpec = ColorSpec(color)
        }
    }
}
