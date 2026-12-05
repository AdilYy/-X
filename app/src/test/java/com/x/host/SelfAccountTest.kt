package com.x.host

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class SelfAccountTest {
    private class Preferences {
        val values = HashMap<String, String>()
        val listeners = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()
        val proxy = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> { listeners.add(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener); null }
                "unregisterOnSharedPreferenceChangeListener" -> { listeners.remove(args!![0] as SharedPreferences.OnSharedPreferenceChangeListener); null }
                else -> error("Unexpected preference call: ${method.name}")
            }
        } as SharedPreferences

        fun set(key: String, value: String) {
            values[key] = value
            listeners.toList().forEach { it.onSharedPreferenceChanged(proxy, key) }
        }
    }
    @Test fun `当前账号变化后不保留首次账号`() {
        var uid = "first"
        val read: (String, String) -> String? = { _, _ -> uid }
        assertEquals("first", SelfAccount.readCurrent(read))
        uid = "second"
        assertEquals("second", SelfAccount.readCurrent(read))
    }

    @Test fun `当前登录键为空不回退到旧账号`() {
        assertEquals("", SelfAccount.readCurrent { file, _ ->
            if (file == "com.tencent.mm_preferences") "" else "old"
        })
    }

    @Test fun `缺失时可以从其他当前账号键读取`() {
        assertEquals("wxid_current", SelfAccount.readCurrent { file, key ->
            if (file == "login_info" && key == "login_weixin_username") " wxid_current " else null
        })
    }

    @Test fun `读取失败和没有账号时返回未知`() {
        assertEquals("", SelfAccount.readCurrent { _, _ -> null })
        assertEquals("", SelfAccount.readCurrent { _, _ -> error("unavailable") })
    }

    @Test fun `切出又切回账号的两次变化均能观察且无关偏好不触发`() {
        val files = HashMap<String, Preferences>()
        val observed = ArrayList<String>()
        val stop = SelfAccount.observeCurrent({ files.getOrPut(it, ::Preferences).proxy }) {
            observed.add(SelfAccount.readCurrent { file, key -> files[file]?.values?.get(key) })
        }
        try {
            val current = files.getValue("com.tencent.mm_preferences")
            current.set("unrelated", "value")
            assertTrue(observed.isEmpty())
            current.set("login_weixin_username", "first")
            current.set("login_weixin_username", "second")
            current.set("login_weixin_username", "first")
            assertEquals(listOf("first", "second", "first"), observed)
        } finally { stop() }
        assertTrue(files.values.all { it.listeners.isEmpty() })
        files.getValue("com.tencent.mm_preferences").set("login_weixin_username", "third")
        assertEquals(3, observed.size)
    }

    @Test fun `清空登录偏好也会通知且停止后不再收到事件`() {
        val files = HashMap<String, Preferences>()
        var calls = 0
        val stop = SelfAccount.observeCurrent({ files.getOrPut(it, ::Preferences).proxy }) { calls++ }
        val current = files.getValue("login_info")
        current.listeners.toList().forEach { it.onSharedPreferenceChanged(current.proxy, null) }
        assertEquals(1, calls)
        stop()
        current.set("login_user_name", "other")
        assertEquals(1, calls)
    }
}
