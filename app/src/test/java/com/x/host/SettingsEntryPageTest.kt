package com.x.host

import org.junit.Assert.*
import org.junit.Test

class SettingsEntryPageTest {
    @Test fun `消息或群聊页面标题未出现时不挂入口`() {
        assertFalse(SettingsEntryPage.allows(false, false, true, ""))
    }

    @Test fun `无设置页身份即使顶部有设置文字也不挂入口`() {
        assertFalse(SettingsEntryPage.allows(false, false, true, "设置"))
    }

    @Test fun `设置主页Fragment标题未绘制时仍可显示入口`() {
        assertTrue(SettingsEntryPage.allows(false, true, true, ""))
    }

    @Test fun `设置主页三种标题均可进入`() {
        for (title in listOf("设置", "設定", "Settings")) {
            assertTrue(SettingsEntryPage.allows(false, true, true, " $title "))
        }
    }

    @Test fun `QQ旧设置容器无标题时等待确认`() {
        assertFalse(SettingsEntryPage.allows(true, false, true, ""))
    }

    @Test fun `QQ旧设置容器只在设置主页显示`() {
        assertTrue(SettingsEntryPage.allows(true, false, true, "设置"))
        assertFalse(SettingsEntryPage.allows(true, false, true, "通用"))
    }

    @Test fun `群设置等子页不能因包含设置二字放行`() {
        for (title in listOf("群设置", "消息设置", "聊天设置", "Settings for group")) {
            assertFalse(SettingsEntryPage.allows(true, false, true, title))
            assertFalse(SettingsEntryPage.allows(false, true, true, title))
        }
    }

    @Test fun `微信已识别设置Activity保持原有标题策略`() {
        assertTrue(SettingsEntryPage.allows(true, false, false, ""))
        assertTrue(SettingsEntryPage.allows(true, false, false, "设置"))
        assertFalse(SettingsEntryPage.allows(false, false, false, "设置"))
        assertFalse(SettingsEntryPage.allows(true, false, false, "通用"))
    }

    @Test fun `设置Fragment归属仅对自己的Activity有效`() {
        val scope = SettingsEntryScope<Any>()
        val fragment = Any()
        val settings = Any()
        scope.resume(fragment, settings)
        assertTrue(scope.contains(settings))
        assertFalse(scope.contains(Any()))
    }

    @Test fun `离开后即使延迟复核时标题为空也不能重挂`() {
        val scope = SettingsEntryScope<Any>()
        val fragment = Any()
        val owner = Any()
        scope.resume(fragment, owner)
        assertSame(owner, scope.pause(fragment))
        assertFalse(SettingsEntryPage.allows(false, scope.contains(owner), true, ""))
        assertNull(scope.pause(fragment))
    }

    @Test fun `移除一个Fragment不清除同页另一个有效归属`() {
        val scope = SettingsEntryScope<Any>()
        val first = Any()
        val second = Any()
        val owner = Any()
        scope.resume(first, owner)
        scope.resume(second, owner)
        scope.pause(first)
        assertTrue(scope.contains(owner))
        scope.pause(second)
        assertFalse(scope.contains(owner))
    }

    @Test fun `Fragment更换容器及回滚清理旧归属`() {
        val scope = SettingsEntryScope<Any>()
        val fragment = Any()
        val previous = Any()
        val current = Any()
        scope.resume(fragment, previous)
        scope.resume(fragment, current)
        assertFalse(scope.contains(previous))
        assertTrue(scope.contains(current))
        scope.clear()
        assertFalse(scope.contains(current))
    }
}
