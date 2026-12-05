package com.x.ui

import org.junit.Assert.*
import org.junit.Test

class DataActionConfirmationStateTest {
    @Test fun `取消或返回不执行数据操作且退出前保留目标`() {
        val state = DataActionConfirmationState()
        state.open(ClearTarget.DELETED)
        val request = requireNotNull(state.request)
        assertNull(state.finish(request))
        state.dismiss()
        assertSame(request, state.request)
        assertFalse(request.visible)
        assertNull(state.finish(request))
        assertNull(state.request)
    }

    @Test fun `确认只在退出完成后交付一次且期间不被新目标覆盖`() {
        val state = DataActionConfirmationState()
        state.open(ClearTarget.BACKUPS)
        val request = requireNotNull(state.request)
        state.confirm()
        state.confirm()
        state.open(ClearTarget.DELETED)
        assertSame(request, state.request)
        assertEquals(ClearTarget.BACKUPS, state.finish(request))
        assertNull(state.finish(request))
    }

    @Test fun `旧窗口完成回调不关闭后来打开的确认且取消后点击无效`() {
        val state = DataActionConfirmationState()
        state.open(ClearTarget.IMPORT)
        val previous = requireNotNull(state.request)
        state.dismiss()
        state.confirm()
        assertNull(state.finish(previous))
        state.open(ClearTarget.DEX_CACHE)
        val current = requireNotNull(state.request)
        assertNull(state.finish(previous))
        assertSame(current, state.request)
        state.confirm()
        assertEquals(ClearTarget.DEX_CACHE, state.finish(current))
    }
}
