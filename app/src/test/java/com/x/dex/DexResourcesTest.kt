package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class DexResourcesTest {
    @Test fun `初始化成功的资源交给调用方关闭`() {
        var closed = false
        val resource = AutoCloseable { closed = true }
        assertSame(resource, initializeDexResource({ resource }) {})
        assertEquals(false, closed)
        resource.close()
        assertEquals(true, closed)
    }

    @Test fun `初始化后续步骤失败立即释放资源并保留原异常`() {
        val failure = IllegalStateException("callback")
        var closed = false
        val actual = assertThrows(IllegalStateException::class.java) {
            initializeDexResource({ AutoCloseable { closed = true } }) { throw failure }
        }
        assertSame(failure, actual)
        assertEquals(true, closed)
    }

    @Test fun `初始化与释放同时失败保留被抑制异常`() {
        val failure = IllegalStateException("initialize")
        val closeFailure = IllegalArgumentException("close")
        val actual = assertThrows(IllegalStateException::class.java) {
            initializeDexResource({ AutoCloseable { throw closeFailure } }) { throw failure }
        }
        assertSame(failure, actual)
        assertSame(closeFailure, actual.suppressed.single())
    }

    @Test fun `创建失败不执行初始化回调`() {
        var initialized = false
        assertThrows(IllegalStateException::class.java) {
            initializeDexResource<AutoCloseable>({ throw IllegalStateException("open") }) { initialized = true }
        }
        assertEquals(false, initialized)
    }
}
