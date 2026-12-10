package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Test

class ExtLoginSelectionTest {
    @Test fun `同步和自动登录分别使用宿主对应字段`() {
        val page = LoginPage()
        assertEquals("同步聊天记录", LoginReflection.field(page, ExtLoginSelection.SYNC_FIELD))
        assertEquals("自动登录设备", LoginReflection.field(page, ExtLoginSelection.AUTO_FIELD))
    }

    private class LoginPage {
        @JvmField val C = "同步聊天记录"
        @JvmField val A = "自动登录设备"
    }

    @Test fun `同步记录在自动登录复选框联动后恢复`() {
        var sync = false
        var auto = true
        val order = ArrayList<String>()

        ExtLoginSelection.apply(
                syncChecked = true,
                autoChecked = false,
                setSync = { value -> order += "sync"; sync = value },
                setAuto = { value -> order += "auto"; auto = value; if (!value) sync = false }
        )

        assertEquals(listOf("auto", "sync"), order)
        assertEquals(true, sync)
        assertEquals(false, auto)
    }
}
