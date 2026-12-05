package com.x.dex

import com.x.rule.AnchorRule
import java.lang.reflect.Method
import org.junit.Assert.*
import org.junit.Test

class AnchorConvergenceTest {
    interface Contract { fun call(): Int }
    class PublicTarget : Contract { override fun call() = 1 }
    class PrivateTarget { private fun call() = 2 }
    class StaticTarget { companion object { @JvmStatic fun call() = 3 } }

    private class Store : DexCacheStore {
        val values = mutableMapOf<String, String>()
        override fun read(key: String) = values[key]
        override fun write(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }
    private class Resolver(store: Store, private val hits: List<Method>) : CachedAnchorResolver<Method>(store, false) {
        var scans = 0
        override val engineName = "test"
        override fun scan(rule: AnchorRule): List<Method> { scans++; return hits }
        override fun ownerOf(hit: Method) = hit.declaringClass.name
        override fun nameOf(hit: Method) = hit.name
        override fun paramCountOf(hit: Method) = hit.parameterCount
        override fun returnTypeOf(hit: Method) = hit.returnType.name
        override fun methodOf(hit: Method, loader: ClassLoader) = hit
        override fun closeEngine() {}
    }
    private val rule = AnchorRule("converge", methodName = "call", returnType = "int", paramCount = 0)
    private val loader = javaClass.classLoader!!
    private fun method(type: Class<*>) = type.getDeclaredMethod("call")

    @Test fun `公开与私有两个具体入口保持歧义`() {
        val store = Store()
        Resolver(store, listOf(method(PublicTarget::class.java), method(PrivateTarget::class.java))).use {
            assertNull(it.resolve(rule, loader))
            assertNull(it.resolve(rule, loader))
            assertEquals(1, it.scans)
        }
        assertTrue(store.values.isEmpty())
    }

    @Test fun `静态方法不因多一分而被采纳`() {
        val store = Store()
        Resolver(store, listOf(method(PublicTarget::class.java), method(StaticTarget::class.java))).use {
            assertNull(it.resolve(rule, loader))
        }
        assertTrue(store.values.isEmpty())
    }

    @Test fun `接口与唯一具体实现仍可收敛`() {
        val store = Store()
        val concrete = method(PublicTarget::class.java)
        Resolver(store, listOf(method(Contract::class.java), concrete)).use {
            assertEquals(concrete, it.resolve(rule, loader))
        }
        assertFalse(store.values.isEmpty())
    }

    @Test fun `全部候选为抽象方法时不抛空集合异常`() {
        val store = Store()
        val abstract = method(Contract::class.java)
        Resolver(store, listOf(abstract, abstract)).use { assertNull(it.resolve(rule, loader)) }
        assertTrue(store.values.isEmpty())
    }
}
