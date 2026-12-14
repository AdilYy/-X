package com.x.feature.wechat

import android.content.SharedPreferences
import com.x.config.ConfigSource
import com.x.config.XConfig
import java.time.Instant
import java.time.ZoneId

internal data class StepQuietWindow(val startMinute: Int, val endMinute: Int) {
    fun covers(minuteOfDay: Int): Boolean = when {
        startMinute == endMinute -> false
        startMinute < endMinute -> minuteOfDay in startMinute until endMinute
        else -> minuteOfDay >= startMinute || minuteOfDay < endMinute
    }

    companion object {
        fun parse(start: String, end: String): StepQuietWindow? {
            val from = parseMinute(start) ?: return null
            val to = parseMinute(end) ?: return null
            return if (from == to) null else StepQuietWindow(from, to)
        }

        fun parseMinute(value: String): Int? {
            val parts = value.trim().split(':')
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }
    }
}

internal data class WeChatStepPlan(val increment: Int, val stopAt: Long, val quiet: StepQuietWindow?)

internal object WeChatStepMath {
    const val MINUTE_MILLIS = 60_000L
    const val MIN_INTERVAL_MINUTES = 5
    const val MAX_INTERVAL_MINUTES = 30

    fun plan(config: ConfigSource): WeChatStepPlan = WeChatStepPlan(
            increment(config.getString(XConfig.KEY_WECHAT_STEP_AUTO_STEP, XConfig.DEFAULT_WECHAT_STEP_AUTO_STEP)),
            stopAt(config.getString(XConfig.KEY_WECHAT_STEP_AUTO_STOP, XConfig.DEFAULT_WECHAT_STEP_AUTO_STOP)),
            StepQuietWindow.parse(config.getString(XConfig.KEY_WECHAT_STEP_QUIET_START, ""),
                    config.getString(XConfig.KEY_WECHAT_STEP_QUIET_END, ""))
    )

    fun increment(value: String): Int = value.trim().toIntOrNull()
            ?.coerceIn(0, XConfig.MAX_WECHAT_STEP_AUTO_STEP) ?: 0

    fun stopAt(value: String): Long = value.trim().toLongOrNull()
            ?.coerceIn(XConfig.MIN_WECHAT_STEP_AUTO_STOP.toLong(), XConfig.MAX_WECHAT_STEP_AUTO_STOP.toLong())
            ?: XConfig.DEFAULT_WECHAT_STEP_AUTO_STOP.toLong()

    fun dayKey(millis: Long): Int = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).let {
        it.year * 10_000 + it.monthValue * 100 + it.dayOfMonth
    }

    fun room(stopAt: Long, base: Long): Long = (stopAt - base).coerceAtLeast(0L)

    fun randomInterval(lastMillis: Long): Int {
        var x = lastMillis / MINUTE_MILLIS
        x = (x xor (x ushr 30)) * -0x40a7b892e31b1a47L
        x = (x xor (x ushr 27)) * -0x6b2fb644ecceee15L
        x = x xor (x ushr 31)
        val span = MAX_INTERVAL_MINUTES - MIN_INTERVAL_MINUTES + 1
        return MIN_INTERVAL_MINUTES + ((x ushr 1) % span).toInt()
    }

    data class Accrual(val steps: Long, val cursor: Long)

    /** 按完整间隔累计，静默时段仅推进计时。 */
    fun accrue(lastMillis: Long, now: Long, increment: Int, quiet: StepQuietWindow?): Accrual {
        if (lastMillis <= 0L || now <= lastMillis || increment <= 0) return Accrual(0L, now)
        val zone = ZoneId.systemDefault()
        var cursor = maxOf(lastMillis, now - 24 * 60 * MINUTE_MILLIS)
        var steps = 0L
        while (true) {
            val interval = randomInterval(cursor) * MINUTE_MILLIS
            if (now - cursor < interval) break
            cursor += interval
            if (quiet != null) {
                val time = Instant.ofEpochMilli(cursor).atZone(zone)
                if (quiet.covers(time.hour * 60 + time.minute)) continue
            }
            steps += increment
        }
        return Accrual(steps, cursor)
    }
}

/** 单个微信账号当天的计步、增量和已提交总数。 */
internal data class WeChatStepProgress(
        val day: Int,
        val real: Long? = null,
        val manual: Long = 0,
        val automatic: Long = 0,
        val cursor: Long = 0,
        val submitted: Long? = null
) {
    val total: Long? get() = real?.let {
        (it + manual + automatic).coerceAtMost(Int.MAX_VALUE.toLong())
    }

    fun observe(value: Long?): WeChatStepProgress =
            if (value != null && value in 0L..Int.MAX_VALUE && value > (real ?: -1L)) copy(real = value) else this

    fun advance(plan: WeChatStepPlan, now: Long): WeChatStepProgress {
        if (plan.increment == 0) return copy(cursor = 0)
        val current = total ?: return this
        val accrued = WeChatStepMath.accrue(cursor, now, plan.increment, plan.quiet)
        val available = WeChatStepMath.room(plan.stopAt, current)
        return copy(automatic = automatic + minOf(accrued.steps, available), cursor = accrued.cursor)
    }

    fun add(amount: Int): WeChatStepProgress {
        require(amount in 1..XConfig.MAX_WECHAT_STEP_BOOST)
        require((total ?: (manual + automatic)) + amount <= Int.MAX_VALUE) { "步数超出范围" }
        return copy(manual = manual + amount)
    }

    fun markSubmitted(value: Long): WeChatStepProgress =
            if (value > (submitted ?: -1L) && value <= (total ?: -1L)) copy(submitted = value) else this

    fun save(store: SharedPreferences) {
        check(store.edit().putInt("day", day).putLong("real", real ?: -1L)
                .putLong("manual", manual).putLong("automatic", automatic)
                .putLong("cursor", cursor).putLong("submitted", submitted ?: -1L).commit()) {
            "步数保存失败"
        }
    }

    companion object {
        fun read(store: SharedPreferences, day: Int): WeChatStepProgress {
            val values = store.all
            if (values["day"] != day) return WeChatStepProgress(day)
            fun count(key: String) = (values[key] as? Long)?.takeIf { it in 0L..Int.MAX_VALUE }
            return WeChatStepProgress(day, count("real"), count("manual") ?: 0L, count("automatic") ?: 0L,
                    values["cursor"] as? Long ?: 0L, count("submitted"))
        }
    }
}
