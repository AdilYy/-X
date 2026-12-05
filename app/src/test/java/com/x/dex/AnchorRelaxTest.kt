package com.x.dex

import com.x.rule.AnchorRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

/** 内存缓存存储。 */
private class RelaxStore : DexCacheStore {
    val data = HashMap<String, String>()

    override fun read(key: String): String? = data[key]

    override fun write(key: String, value: String?) {
        if (value == null) data.remove(key) else data[key] = value
    }
}

/** 带方法名条件时返回空，去掉方法名后返回固定命中，用来验证放宽流程。 */
private class RelaxResolver(
        cache: DexCacheStore?,
        private val relaxedHits: List<String> = listOf("length")
) : CachedAnchorResolver<String>(cache, false) {

    var scans = 0

    override val engineName: String = "relax"

    override fun scan(rule: AnchorRule): List<String> {
        scans++
        return if (rule.methodName == null) relaxedHits else emptyList()
    }

    override fun ownerOf(hit: String): String = "java.lang.String"

    override fun nameOf(hit: String): String = hit

    override fun paramCountOf(hit: String): Int = 0

    override fun returnTypeOf(hit: String): String = "int"

    override fun methodOf(hit: String, loader: ClassLoader): Method =
            String::class.java.getDeclaredMethod("length")

    override fun closeEngine() {}
}

/** 方法名失配后的放宽解析。 */
class AnchorRelaxTest {

    private val loader: ClassLoader = AnchorRelaxTest::class.java.classLoader
            ?: ClassLoader.getSystemClassLoader()

    @Test
    fun `严格条件未命中时去掉方法名再查一轮`() {
        AnchorParseStats.begin()
        val store = RelaxStore()
        val resolver = RelaxResolver(store)
        val rule = AnchorRule(
                id = "t_relax", name = "放宽", strings = listOf("seed"),
                methodName = "oldName", paramCount = 0, returnType = "int")

        val result = resolver.resolveAll(rule, loader)

        assertEquals(1, result.size)
        assertEquals(2, resolver.scans)
        assertTrue(store.data.keys.any { it.endsWith("t_relax") })
    }

    @Test
    fun `只有方法名的规则不放宽`() {
        AnchorParseStats.begin()
        val resolver = RelaxResolver(null)
        val rule = AnchorRule(
                id = "t_name_only", name = "仅方法名", methodName = "oldName",
                paramCount = 0, returnType = "int")

        assertTrue(resolver.resolveAll(rule, loader).isEmpty())
        assertEquals(1, resolver.scans)
    }

    @Test
    fun `放宽不采纳构造器与类初始化器`() {
        AnchorParseStats.begin()
        val resolver = RelaxResolver(null, listOf("<init>", "<clinit>"))
        val rule = AnchorRule(
                id = "t_ctor", name = "构造器", classStrings = listOf("seed"),
                methodName = "oldName", paramCount = 0, returnType = "void")

        assertTrue(resolver.resolveAll(rule, loader).isEmpty())
        assertEquals(2, resolver.scans)
    }
}
