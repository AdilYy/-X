package com.x.hook

import org.junit.Assert.*
import org.junit.Test

class HookInstallationTest {
    @Test fun `必需钩子返回失败后不能完成且逆序回滚`() {
        val released = mutableListOf<Int>()
        val scope = HookInstallation<Int>({ released.add(it) })
        scope.install("first") { 1 }
        scope.install("second") { 2 }
        assertNull(scope.install("bad") { error("failure") })
        assertThrows(IllegalStateException::class.java) { scope.complete() }
        scope.rollback()
        assertEquals(listOf(2, 1), released)
        assertFalse(scope.isActive)
    }

    @Test fun `可选钩子失败保留已装句柄并报告部分可用`() {
        val released = mutableListOf<Int>()
        val scope = HookInstallation<Int>({ released.add(it) })
        scope.install("required") { 1 }
        scope.install("optional", false) { error("failure") }
        assertEquals(listOf("optional"), scope.complete())
        assertTrue(scope.isActive)
        assertTrue(released.isEmpty())
    }

    @Test fun `回滚不会执行迟到的异步安装`() {
        val scope = HookInstallation<Int>({})
        scope.rollback()
        var called = false
        assertNull(scope.install("late") { called = true; 1 })
        assertFalse(called)
    }

    @Test fun `迟到的必需安装失败撤销本功能已有钩子`() {
        val released = mutableListOf<Int>()
        val failures = mutableListOf<String>()
        val scope = HookInstallation<Int>({ released.add(it) }, { id, _ -> failures.add(id) })
        scope.install("required") { 1 }
        scope.complete()
        scope.install("late") { error("failure") }
        assertEquals(listOf(1), released)
        assertEquals(listOf("late"), failures)
        assertFalse(scope.isActive)
    }

    @Test fun `单个卸载异常不影响其他句柄与重复回滚`() {
        val released = mutableListOf<Int>()
        val scope = HookInstallation<Int>({ released.add(it); if (it == 2) error("release") })
        scope.install("first") { 1 }
        scope.install("second") { 2 }
        scope.rollback()
        scope.rollback()
        assertEquals(listOf(2, 1), released)
    }

    @Test fun `另一个功能的句柄不受回滚影响`() {
        val released = mutableListOf<Int>()
        val first = HookInstallation<Int>({ released.add(it) })
        val second = HookInstallation<Int>({ released.add(it) })
        first.install("one") { 1 }
        second.install("two") { 2 }
        second.complete()
        first.rollback()
        assertEquals(listOf(1), released)
        assertTrue(second.isActive)
    }
}
