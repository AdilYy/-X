package com.x.ai

import android.content.Context
import android.content.SharedPreferences

/** 当前宿主的本地用量账本，按天保留最近三十天。 */
internal class AiUsageStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("x_ai_usage", Context.MODE_PRIVATE)

    fun snapshot(): AiUsageTotals = synchronized(lock) {
        fun count(key: String): Long? = if (preferences.contains(key)) preferences.getLong(key, 0).coerceAtLeast(0) else null
        AiUsageTotals(count("input"), count("output"), count("total"), count("cached"), count("reasoning"),
                count("reported") ?: 0, count("unreported") ?: 0,
                count("requests") ?: 0, count("auto_replies") ?: 0)
    }

    /** 最近七天（含今天）的每日用量，缺少记录的日期为 0。 */
    fun daily(): List<AiUsageDay> = synchronized(lock) {
        val today = dayIndex(System.currentTimeMillis())
        (DAYS - 1 downTo 0).map { offset ->
            val day = today - offset
            val raw = preferences.getString(DAY_KEY + day, null)
            AiUsageDay(day, raw?.substringBefore(',')?.toLongOrNull() ?: 0,
                    raw?.substringAfterLast(',')?.toLongOrNull() ?: 0)
        }
    }

    fun record(usage: AiUsage) = synchronized(lock) {
        val next = snapshot().add(usage)
        val editor = preferences.edit()
        listOf("input" to next.input, "output" to next.output, "total" to next.total,
                "cached" to next.cached, "reasoning" to next.reasoning,
                "reported" to next.reported, "unreported" to next.unreported).forEach { (key, value) ->
            if (value != null) editor.putLong(key, value)
        }
        putDay(editor, System.currentTimeMillis(), usage.total ?: sum(usage.input, usage.output), 0)
        check(editor.commit()) { "AI 用量统计保存失败" }
    }

    fun recordRequest(autoReply: Boolean) = synchronized(lock) {
        val next = snapshot().addRequest(autoReply)
        val editor = preferences.edit().putLong("requests", next.requests).putLong("auto_replies", next.autoReplies)
        putDay(editor, System.currentTimeMillis(), 0, 1)
        check(editor.commit()) { "AI 请求统计保存失败" }
    }

    fun observe(changed: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "reported" || key == "unreported" || key == "requests" || key == "auto_replies") changed()
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** 累加当天用量并清理超过保留期的日期。 */
    private fun putDay(editor: SharedPreferences.Editor, now: Long, tokens: Long, requests: Long) {
        val today = dayIndex(now)
        val key = DAY_KEY + today
        val current = preferences.getString(key, null)
        val dayTokens = (current?.substringBefore(',')?.toLongOrNull() ?: 0) + tokens
        val dayRequests = (current?.substringAfterLast(',')?.toLongOrNull() ?: 0) + requests
        editor.putString(key, "$dayTokens,$dayRequests")
        preferences.all.keys.filter { it.startsWith(DAY_KEY) }.forEach { old ->
            val day = old.removePrefix(DAY_KEY).toLongOrNull() ?: return@forEach
            if (day < today - KEEP_DAYS + 1) editor.remove(old)
        }
    }

    private fun dayIndex(now: Long): Long = (now + java.util.TimeZone.getDefault().getOffset(now)) / MILLIS_PER_DAY

    private fun sum(first: Long?, second: Long?): Long = when {
        first == null -> second ?: 0
        second == null -> first
        else -> first + minOf(second, Long.MAX_VALUE - first)
    }

    private companion object {
        val lock = Any()
        const val MILLIS_PER_DAY = 86_400_000L
        const val DAYS = 7
        const val KEEP_DAYS = 30
        const val DAY_KEY = "d_"
    }
}
