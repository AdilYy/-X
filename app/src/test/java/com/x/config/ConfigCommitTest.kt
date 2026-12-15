package com.x.config

import com.x.diagnostics.MemoryPreferences
import org.junit.Assert.*
import org.junit.Test

class ConfigCommitTest {
    private val prefs = MemoryPreferences().apply { edit().putBoolean("before", true).apply() }
    private val incoming = mapOf("before" to false, "new" to "text")

    @Test fun invalidSectionsLeaveSettingsUntouched() {
        assertThrows(IllegalStateException::class.java) {
            XConfigTransfer.applySettings(prefs, incoming) { error("invalid section") }
        }
        assertEquals(1, prefs.applyCount)
        assertEquals(mapOf("before" to true), prefs.all)
    }

    @Test fun failedDatabaseCommitRestoresOverwrittenAndAbsentKeys() {
        assertThrows(IllegalStateException::class.java) {
            XConfigTransfer.applySettings(prefs, incoming) { save ->
                save()
                assertEquals(incoming, prefs.all)
                prefs.edit().putString("unrelated", "preserved").apply()
                error("transaction failed")
            }
        }
        assertEquals(mapOf("before" to true, "unrelated" to "preserved"), prefs.all)
    }

    @Test fun successAppliesAllValuesOnce() {
        assertEquals(2, XConfigTransfer.applySettings(prefs, incoming) { it() })
        assertEquals(incoming, prefs.all)
        assertEquals(2, prefs.applyCount)
    }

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
