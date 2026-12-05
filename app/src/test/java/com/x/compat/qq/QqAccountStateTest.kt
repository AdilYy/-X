package com.x.compat.qq

import org.junit.Assert.*
import org.junit.Test

class QqAccountStateTest {
    @Test fun `同账号同实例保留会话`() {
        var cleared = 0
        val state = QqAccountState { cleared++ }
        val app = Any()
        val session = state.update(app, "one")
        assertSame(session, state.update(app, "one"))
        assertEquals(1, cleared)
    }

    @Test fun `账号变化使旧会话与缓存失效`() {
        val cache = mutableListOf("old")
        val state = QqAccountState { cache.clear() }
        val app = Any()
        val old = state.update(app, "one")
        cache.add("message")
        val current = state.update(app, "two")
        assertNotSame(old, current)
        assertTrue(cache.isEmpty())
        assertEquals("two", current?.uid)
    }

    @Test fun `相同账号替换实例也使旧回调失效`() {
        val state = QqAccountState {}
        val old = state.update(Any(), "one")
        assertNotSame(old, state.update(Any(), "one"))
    }

    @Test fun `退出后重新登录同账号不复活旧会话`() {
        val state = QqAccountState {}
        val app = Any()
        val old = state.update(app, "one")
        assertNull(state.update(app, ""))
        assertNotSame(old, state.update(app, "one"))
    }

    @Test fun `运行时未就绪不缓存失败并使旧会话失效`() {
        val state = QqAccountState {}
        assertNull(state.update(null, "one"))
        val app = Any()
        val old = state.update(app, "one")
        assertNotNull(old)
        assertNull(state.update(null, "one"))
        assertNotSame(old, state.update(app, "one"))
    }
}
