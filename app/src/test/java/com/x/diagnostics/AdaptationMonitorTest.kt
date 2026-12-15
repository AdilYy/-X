package com.x.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptationMonitorTest {
    @Test fun lateChangeAndRetryBudget() {
        var input: String? = "base"
        var checks = 0
        val monitor = AdaptationMonitor("base", false, { input }, { checks++ })
        monitor.inspect()
        input = null
        monitor.inspect()
        assertEquals(0, checks)
        input = "patched"
        monitor.inspect()
        monitor.completed("patched", false)
        repeat(10) { monitor.inspect() }
        assertEquals(3, checks)
        input = "updated"
        monitor.inspect()
        monitor.completed("updated", true)
        monitor.inspect()
        assertEquals(4, checks)
    }
}
