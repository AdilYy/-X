package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 重定位选址单测。 */
class RelocatorTest {

    /** 宿主夹具。 */
    private class Host {
        fun c(a: Int) {}
        fun c(a: Int, b: Int) {}
        fun c(a: Int, b: Int, c: Int, d: Int, e: Int) {}
        fun c(a: Int, b: Int, c: Int, d: Int): String? = null
        fun drift(a: Int, b: Int) {}
        fun twin(a: Int, b: Int) {}
        fun twin(a: Int, b: Int, c: Int, d: Int) {}
        fun varied(a: Int) {}
        fun varied(a: Int, b: Int) {}
        fun varied(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int) {}
    }

    @Test
    fun `参数个数相同时直接命中`() {
        val result = Relocator.pick(Host::class.java, "c", "void", 2)
        assertNotNull(result.method)
        assertEquals(2, result.method!!.parameterTypes.size)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `返回类型不同不参与候选`() {
        val result = Relocator.pick(Host::class.java, "c", "java.lang.String", 2)
        assertNotNull(result.method)
        assertEquals(4, result.method!!.parameterTypes.size)
        assertEquals(1, result.matched)
    }

    @Test
    fun `参数漂移且唯一时命中最近的`() {
        val result = Relocator.pick(Host::class.java, "drift", "void", 3)
        assertNotNull(result.method)
        assertEquals(2, result.method!!.parameterTypes.size)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `距离唯一时不平局`() {
        val result = Relocator.pick(Host::class.java, "varied", "void", 3)
        assertNotNull(result.method)
        assertEquals(2, result.method!!.parameterTypes.size)
        assertEquals(3, result.matched)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `距离并列时放弃`() {
        val result = Relocator.pick(Host::class.java, "twin", "void", 3)
        assertNull(result.method)
        assertEquals(2, result.matched)
        assertTrue(result.ambiguous)
    }

    @Test
    fun `没有同名同返回类型时不算歧义`() {
        val result = Relocator.pick(Host::class.java, "missing", "void", 1)
        assertNull(result.method)
        assertEquals(0, result.matched)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `数组类型名与 DEX 描述符一致`() {
        assertEquals("java.lang.String[]", Relocator.javaTypeName(Array<String>::class.java))
        assertEquals("int[][]", Relocator.javaTypeName(Array<IntArray>::class.java))
        assertEquals("void", Relocator.javaTypeName(Void.TYPE))
    }
}
