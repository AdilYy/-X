package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class VoiceForwardDispatchTest {
    @Test fun `放行时原方法抛异常也只执行一次`() {
        var calls = 0
        val error = IllegalStateException("host")
        try {
            VoiceForwardDispatch.run({ calls++; throw error }, { null }, { fail("不能捕获宿主异常") })
            fail("应传播原异常")
        } catch (actual: IllegalStateException) { assertSame(error, actual) }
        assertEquals(1, calls)
    }

    @Test fun `识别失败交回原方法一次`() {
        var failures = 0
        var calls = 0
        assertEquals("host", VoiceForwardDispatch.run({ calls++; "host" }, { error("inspect") }, { failures++ }))
        assertEquals(1, calls)
        assertEquals(1, failures)
    }

    @Test fun `接管后异常不回放可能已产生副作用的原方法`() {
        var failures = 0
        var calls = 0
        val action: () -> Unit = { error("claimed") }
        assertNull(VoiceForwardDispatch.run({ calls++ }, { action }, { failures++ }))
        assertEquals(0, calls)
        assertEquals(1, failures)
    }

    @Test fun `接管成功不调用宿主原方法`() {
        var actions = 0
        val action: () -> Unit = { actions++ }
        assertNull(VoiceForwardDispatch.run({ fail("不能放行") }, { action }, { fail("不能失败") }))
        assertEquals(1, actions)
    }
}
