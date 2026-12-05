package com.x.config

import org.junit.Assert.*
import org.junit.Test

class ConfigCommitTest {
    @Test fun `小程序配置短暂读不到时保留最后成功快照`() {
        var now = 0L
        var current: Map<String, *>? = mapOf(XConfig.KEY_SKIP_MINI_PROGRAM_SPLASH_ADS to true)
        val snapshot = HostConfigSnapshot({ current }, { now })
        val source = HostPrefsConfigSource(null, null, snapshot::read)
        assertTrue(source.getBoolean(XConfig.KEY_SKIP_MINI_PROGRAM_SPLASH_ADS, false))
        current = null
        now = 1000
        assertTrue(source.getBoolean(XConfig.KEY_SKIP_MINI_PROGRAM_SPLASH_ADS, false))
        current = mapOf(XConfig.KEY_SKIP_MINI_PROGRAM_SPLASH_ADS to false)
        now = 2000
        assertFalse(source.getBoolean(XConfig.KEY_SKIP_MINI_PROGRAM_SPLASH_ADS, true))
        current = emptyMap<String, Any>()
        now = 3000
        assertFalse(source.getBoolean(XConfig.KEY_SKIP_MINI_PROGRAM_SPLASH_ADS, false))
    }

    @Test fun `配置读取异常沿用快照并在下一次读取恢复`() {
        var now = 0L
        var failed = false
        val snapshot = HostConfigSnapshot({
            if (failed) error("config unavailable")
            mapOf("on" to true)
        }, { now })
        assertEquals(true, snapshot.read()!!["on"])
        failed = true
        now = 1000
        assertEquals(true, snapshot.read()!!["on"])
        failed = false
        now = 2000
        assertEquals(true, snapshot.read()!!["on"])
    }

    @Test fun `子进程定时读取新值并识别删除和异常后恢复`() {
        var now = 0L
        var reads = 0
        var current: Map<String, *>? = mapOf("on" to false)
        val snapshot = HostConfigSnapshot({ reads++; current }, { now })
        val source = HostPrefsConfigSource(null, null, snapshot::read)
        assertFalse(source.getBoolean("on", true))
        current = mapOf("on" to true)
        assertFalse(source.getBoolean("on", true))
        now = 1000
        assertTrue(source.getBoolean("on", false))
        current = emptyMap<String, Any>()
        now = 2000
        assertFalse(source.getBoolean("on", false))
        assertEquals(3, reads)
        current = null
        now = 3000
        assertEquals("default", source.getString("text", "default"))
        current = mapOf("text" to "new")
        now = 4000
        assertEquals("new", source.getString("text", "default"))
    }
}
