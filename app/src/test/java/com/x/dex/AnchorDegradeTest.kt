package com.x.dex

import com.x.rule.AnchorRule
import com.x.core.MethodDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

/** 内存缓存存储。 */
private class TestStore : DexCacheStore {
    val data = HashMap<String, String>()

    override fun read(key: String): String? = data[key]

    override fun write(key: String, value: String?) {
        if (value == null) data.remove(key) else data[key] = value
    }
}

/** 只有一条候选的假解析器；命中 String#length() 便于走完整条反解链路。 */
private class FakeResolver(cache: DexCacheStore?, veto: String?) :
        CachedAnchorResolver<String>(cache, false, veto) {

    var scans = 0
    var unavailable = false

    override val engineName: String = "fake"

    override fun scan(rule: AnchorRule): List<String> {
        scans++
        if (unavailable) throw AnchorEngineUnavailableException(engineName, "测试故障")
        return listOf("java.lang.String")
    }

    override fun ownerOf(hit: String): String = hit

    override fun nameOf(hit: String): String = "length"

    override fun paramCountOf(hit: String): Int = 0

    override fun returnTypeOf(hit: String): String = "int"

    override fun methodOf(hit: String, loader: ClassLoader): Method =
            String::class.java.getDeclaredMethod("length")

    override fun closeEngine() {}

    fun methodsOf(clazz: Class<*>): List<Method> = declaredMethodsOf(clazz)
}

/** 降级与类方法表缓存单测。 */
class AnchorDegradeTest {

    private val rule = AnchorRule(id = "t_degrade", name = "降级", methodName = "length")

    private val loader: ClassLoader = AnchorDegradeTest::class.java.classLoader
            ?: ClassLoader.getSystemClassLoader()

    @Test
    fun `降级时未命中缓存不扫描也不写失败标记`() {
        AnchorParseStats.begin()
        val store = TestStore()
        val resolver = FakeResolver(store, "等待主进程超时")

        val result = resolver.resolveAll(rule, loader)

        assertTrue(result.isEmpty())
        assertEquals(0, resolver.scans)
        assertEquals(1, AnchorParseStats.skipped())
        assertFalse(store.data.keys.any { it.endsWith("|failed") })
    }

    @Test
    fun `允许扫描时正常命中并回写缓存`() {
        AnchorParseStats.begin()
        val store = TestStore()
        val resolver = FakeResolver(store, null)

        val result = resolver.resolveAll(rule, loader)

        assertEquals(1, result.size)
        assertEquals(1, resolver.scans)
        assertEquals(0, AnchorParseStats.skipped())
        assertTrue(store.data.values.any { it == MethodDescriptor.of(String::class.java.getDeclaredMethod("length")) })
    }

    @Test
    fun `同一类的方法表只反射一次`() {
        val resolver = FakeResolver(null, null)

        val first = resolver.methodsOf(String::class.java)
        val second = resolver.methodsOf(String::class.java)

        assertSame(first, second)
    }

    @Test
    fun `引擎故障后仍可还原后续目标缓存且不重复扫描`() {
        AnchorParseStats.begin()
        val store = TestStore()
        val cached = AnchorRule(id = "cached", name = "已有缓存", methodName = "length")
        store.data["rule:false:6:cached"] = "java.lang.String#length(0)int"
        val resolver = FakeResolver(store, null).apply { unavailable = true }

        assertTrue(resolver.resolveAll(rule, loader).isEmpty())
        assertEquals(1, resolver.resolveAll(cached, loader).size)
        assertTrue(resolver.resolveAll(rule, loader).isEmpty())
        assertEquals(1, resolver.scans)
        assertEquals(1, AnchorParseStats.hits())
        assertFalse(store.data.keys.any { it.endsWith("|failed") })
    }

    @Test
    fun `缓存提交失败不能标记整轮就绪`() {
        val resolver = FakeResolver(object : DexCacheStore {
            override fun read(key: String): String? = null
            override fun write(key: String, value: String?) {}
            override fun flush() { error("测试提交失败") }
        }, null)
        assertTrue(resolver.canMarkReady)
        resolver.close()
        assertFalse(resolver.canMarkReady)
    }
}
