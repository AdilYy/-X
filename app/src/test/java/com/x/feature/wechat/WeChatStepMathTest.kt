package com.x.feature.wechat

import com.x.config.XConfig
import com.x.diagnostics.MemoryPreferences
import java.util.Calendar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeChatStepMathTest {

    private class Counter(var steps: Long) {
        fun today(): Long = steps
    }

    private class Sport(private val counter: Counter) {
        fun manager() = counter
        fun manager(other: Int): Counter = error("带参方法不应调用")
        fun other() = "无关服务"
    }

    @Test fun `未打开排行榜也能主动读取且刷新不提交步数`() = runBlocking {
        val now = at(12, 0)
        val day = WeChatStepMath.dayKey(now)
        val prefs = MemoryPreferences()
        WeChatStepProgress(day, manual = 120, automatic = 50).save(prefs)
        var owner = "a"
        val today = Counter::class.java.getDeclaredMethod("today")
        var service: Sport? = null
        val reader = WeChatStepReader(Sport::class.java, today) { service }
        val sent = mutableListOf<Long>()
        val runtime = WeChatStepRuntime(FakeConfig(mapOf(XConfig.KEY_WECHAT_STEP to true)), today,
                { owner }, { if (it == "a") prefs else MemoryPreferences() }, { value, _ -> sent.add(value) },
                { now }, reader::instance)
        try {
            withTimeout(5_000) {
                runtime.refresh()
                assertNull(runtime.snapshot.first { it.owner == "a" }.progress.total)
                service = Sport(Counter(2800))
                runtime.refresh()
                val progress = runtime.snapshot.first { it.progress.real == 2800L }.progress
                assertEquals(2970L, progress.total)
                owner = "b"
                runtime.accountChanged()
                service = Sport(Counter(0))
                runtime.refresh()
                assertEquals(0L, runtime.snapshot.first { it.owner == "b" }.progress.total)
            }
            assertTrue(sent.isEmpty())
        } finally { runtime.close() }
    }

    @Test fun `手机计步未就绪时保留手动增量且跨天不沿用旧读数`() {
        var now = at(12, 0)
        val prefs = MemoryPreferences()
        val counter = Counter(-1)
        val sent = mutableListOf<Long>()
        val runtime = WeChatStepRuntime(FakeConfig(mapOf(XConfig.KEY_WECHAT_STEP to true)),
                Counter::class.java.getDeclaredMethod("today"), { "self" }, { prefs },
                { value, _ -> sent.add(value) }, { now }, { counter })
        try {
            runtime.add("self", WeChatStepMath.dayKey(now), 20)
            assertNull(runtime.snapshot.value.progress.total)
            counter.steps = 800
            runtime.add("self", WeChatStepMath.dayKey(now), 30)
            now += 86_400_000L
            counter.steps = 5
            runtime.add("self", WeChatStepMath.dayKey(now), 10)
            assertEquals(listOf(850L, 15L), sent)
        } finally { runtime.close() }
    }

    private fun at(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test fun `静默时段解析与包含边界`() {
        val window = StepQuietWindow.parse("23:00", "07:00")!!
        assertEquals(23 * 60, window.startMinute)
        assertEquals(7 * 60, window.endMinute)
        assertTrue(window.covers(23 * 60))
        assertTrue(window.covers(23 * 60 + 59))
        assertTrue(window.covers(0))
        assertTrue(window.covers(6 * 60 + 59))
        assertTrue(!window.covers(7 * 60))
        assertTrue(!window.covers(22 * 60 + 59))
    }

    @Test fun `静默时段无效或起止相同视为未设置`() {
        assertNull(StepQuietWindow.parse("", ""))
        assertNull(StepQuietWindow.parse("23:00", ""))
        assertNull(StepQuietWindow.parse("24:00", "07:00"))
        assertNull(StepQuietWindow.parse("23:60", "07:00"))
        assertNull(StepQuietWindow.parse("08:00", "08:00"))
    }

    @Test fun `随机间隔在范围内且同一时刻固定`() {
        val last = at(10, 0)
        val interval = WeChatStepMath.randomInterval(last)
        assertTrue(interval in WeChatStepMath.MIN_INTERVAL_MINUTES..WeChatStepMath.MAX_INTERVAL_MINUTES)
        assertEquals(interval, WeChatStepMath.randomInterval(last))
        var changed = false
        for (offset in 0 until 120) {
            val value = WeChatStepMath.randomInterval(last + offset * 60_000L)
            assertTrue(value in WeChatStepMath.MIN_INTERVAL_MINUTES..WeChatStepMath.MAX_INTERVAL_MINUTES)
            if (value != interval) changed = true
        }
        assertTrue(changed)
    }

    @Test fun `自动步数按随机间隔成倍增加`() {
        val last = at(10, 0)
        val now = last + 60 * 60_000L
        val steps = WeChatStepMath.accrue(last, now, 100, null).steps
        assertEquals(0L, steps % 100)
        assertTrue(steps in 200..1200)
        assertEquals(0L, WeChatStepMath.accrue(last, last, 100, null).steps)
        assertEquals(0L, WeChatStepMath.accrue(last, last - 60_000L, 100, null).steps)
        assertEquals(0L, WeChatStepMath.accrue(0L, last, 100, null).steps)
        assertEquals(0L, WeChatStepMath.accrue(last, now, 0, null).steps)
    }

    @Test fun `静默时段内不累计步数`() {
        val window = StepQuietWindow.parse("00:00", "12:00")!!
        assertEquals(0L, WeChatStepMath.accrue(at(11, 0), at(11, 59), 100, window).steps)
        val steps = WeChatStepMath.accrue(at(11, 50), at(12, 10), 100, window).steps
        assertTrue(steps in 0..400)
    }

    @Test fun `跨零点静默时段按当日分钟判断`() {
        val window = StepQuietWindow.parse("23:00", "01:00")!!
        assertEquals(0L, WeChatStepMath.accrue(at(0, 30), at(0, 50), 100, window).steps)
        val steps = WeChatStepMath.accrue(at(0, 50), at(1, 10), 100, window).steps
        assertTrue(steps in 0..400)
    }

    @Test fun `补算最多一天`() {
        val last = at(10, 0) - 3 * 24 * 60 * 60_000L
        val steps = WeChatStepMath.accrue(last, at(10, 0), 100, null).steps
        assertTrue(steps in 0..(24 * 60 / WeChatStepMath.MIN_INTERVAL_MINUTES * 100).toLong())
    }

    @Test fun `配置越界按上下限夹取`() {
        val plan = WeChatStepMath.plan(FakeConfig(mapOf(
                XConfig.KEY_WECHAT_STEP_AUTO_STEP to "5000",
                XConfig.KEY_WECHAT_STEP_AUTO_STOP to "1",
                XConfig.KEY_WECHAT_STEP_QUIET_START to "23:00",
                XConfig.KEY_WECHAT_STEP_QUIET_END to "07:00"
        )))
        assertEquals(XConfig.MAX_WECHAT_STEP_AUTO_STEP, plan.increment)
        assertEquals(XConfig.MIN_WECHAT_STEP_AUTO_STOP.toLong(), plan.stopAt)
        assertEquals(StepQuietWindow(23 * 60, 7 * 60), plan.quiet)
    }

    @Test fun `空白配置取默认值`() {
        val plan = WeChatStepMath.plan(FakeConfig())
        assertEquals(0, plan.increment)
        assertEquals(XConfig.DEFAULT_WECHAT_STEP_AUTO_STOP.toLong(), plan.stopAt)
        assertNull(plan.quiet)
    }

    @Test fun `非法数字不生效`() {
        val plan = WeChatStepMath.plan(FakeConfig(mapOf(
                XConfig.KEY_WECHAT_STEP_AUTO_STEP to "-5",
                XConfig.KEY_WECHAT_STEP_AUTO_STOP to "8"
        )))
        assertEquals(0, plan.increment)
        assertEquals(XConfig.MIN_WECHAT_STEP_AUTO_STOP.toLong(), plan.stopAt)
    }

    @Test fun `同日重复增加和实际走动共同累加且重开后保留`() {
        val now = at(10, 0)
        val day = WeChatStepMath.dayKey(now)
        val prefs = MemoryPreferences()
        val submitted = mutableListOf<Long>()
        fun runtime() = WeChatStepRuntime(FakeConfig(mapOf(XConfig.KEY_WECHAT_STEP to true)), null,
                { "a" }, { prefs }, { value, _ -> submitted.add(value) }, { now })
        val first = runtime()
        first.observe(null, 1200)
        first.add("a", day, 500)
        first.add("a", day, 500)
        first.add("a", day, 0)
        assertEquals(2200L, first.snapshot.value.progress.total)
        first.close()
        val next = runtime()
        next.observe(null, 1250)
        next.add("a", day, 100)
        assertEquals(listOf(1700L, 2200L, 2350L), submitted)
        assertEquals(2350L, next.prepare(null, 0)?.total)
        assertEquals(1250L, next.snapshot.value.progress.real)
        assertEquals(1100L, next.snapshot.value.progress.manual)
        next.close()
    }

    @Test fun `无读数和提交失败均保留增量直到宿主提交成功`() {
        val now = at(10, 0)
        val day = WeChatStepMath.dayKey(now)
        val prefs = MemoryPreferences()
        var attempts = 0
        val runtime = WeChatStepRuntime(FakeConfig(mapOf(XConfig.KEY_WECHAT_STEP to true)), null,
                { "a" }, { prefs }, { _, _ -> attempts++; false }, { now })
        runtime.add("a", day, 50)
        assertNull(runtime.snapshot.value.progress.total)
        assertEquals(0, attempts)
        runtime.observe(null, 0L)
        runtime.add("a", day, 25)
        assertEquals(1, attempts)
        assertNull(runtime.snapshot.value.progress.submitted)
        val target = runtime.prepare(null, 7L)!!
        assertEquals(82L, target.total)
        runtime.submitted(target)
        assertEquals(82L, runtime.snapshot.value.progress.submitted)
        runtime.close()
    }

    @Test fun `自动步数空间到停止值为零`() {
        assertEquals(80_000L, WeChatStepMath.room(100_000L, 20_000L))
        assertEquals(0L, WeChatStepMath.room(100_000L, 100_000L))
        assertEquals(0L, WeChatStepMath.room(100_000L, 130_000L))
    }

    @Test fun `停止值只限制后续自动步数且频繁上传不重置间隔`() {
        val start = at(10, 0)
        val plan = WeChatStepPlan(100, 10_000, null)
        val first = WeChatStepProgress(WeChatStepMath.dayKey(start), 9800).advance(plan, start)
        val tick = start + WeChatStepMath.randomInterval(start) * 60_000L
        val walking = first.observe(9810).advance(plan, tick - 1)
        assertEquals(9910L, walking.advance(plan, tick).total)
        val capped = walking.advance(plan, at(12, 0))
        assertEquals(10_000L, capped.total)
        val added = capped.add(1000).advance(plan, at(13, 0))
        assertEquals(11_000L, added.total)
        assertEquals(11_000L, added.advance(plan.copy(increment = 0), at(14, 0)).total)
    }

    @Test fun `跨日切号和关开关都不能重放之前的操作`() {
        var now = at(12, 0)
        var owner = "a"
        val day = WeChatStepMath.dayKey(now)
        val flags = mutableMapOf(XConfig.KEY_WECHAT_STEP to true)
        val stores = mutableMapOf<String, MemoryPreferences>()
        val runtime = WeChatStepRuntime(FakeConfig(flags), null, { owner },
                { stores.getOrPut(it) { MemoryPreferences() } }, { _, _ -> true }, { now })
        runtime.prepare(null, 100L)
        runtime.add(owner, day, 1000)
        owner = "b"
        runtime.accountChanged()
        runtime.add("a", day, 700)
        assertEquals(5L, runtime.prepare(null, 5L)?.total)
        owner = "a"
        runtime.accountChanged()
        assertEquals(1100L, runtime.prepare(null, 100L)?.total)
        flags[XConfig.KEY_WECHAT_STEP] = false
        runtime.add(owner, day, 500)
        assertNull(runtime.prepare(null, 101L))
        flags[XConfig.KEY_WECHAT_STEP] = true
        assertEquals(1101L, runtime.prepare(null, 101L)?.total)
        now += 86_400_000L
        runtime.add(owner, day, 700)
        assertEquals(9L, runtime.prepare(null, 9L)?.total)
        runtime.close()
    }

    @Test fun `跨天的日期编号不同`() {
        val day = WeChatStepMath.dayKey(at(12, 0))
        val next = WeChatStepMath.dayKey(at(12, 0) + 24 * 60 * 60_000L)
        assertTrue(day != next)
    }
}
