package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 失败分级与指纹组装单测。 */
class FailurePolicyTest {

    @Test
    fun `只有未命中写失败标记`() {
        assertTrue(FailurePolicy.shouldMark(ResolveOutcome.MISS, false))
        assertFalse(FailurePolicy.shouldMark(ResolveOutcome.AMBIGUOUS, false))
        assertFalse(FailurePolicy.shouldMark(ResolveOutcome.MISMATCH, false))
        assertFalse(FailurePolicy.shouldMark(ResolveOutcome.QUERY_ERROR, false))
        assertFalse(FailurePolicy.shouldMark(ResolveOutcome.HIT, false))
    }

    @Test
    fun `重查模式任何结果都不写失败标记`() {
        for (outcome in ResolveOutcome.entries) {
            assertFalse(FailurePolicy.shouldMark(outcome, true))
        }
    }

    @Test
    fun `指纹携带解析器宿主规则版本与补丁指纹`() {
        val scope = DexCacheScope.build("3220|100|200", "v3@asset", "abc123")
        assertEquals("dexkit6|3220|100|200|v3@asset|pabc123", scope)
    }

    @Test
    fun `补丁指纹变化生成不同缓存指纹`() {
        val a = DexCacheScope.build("base", "v3", "aaa")
        val b = DexCacheScope.build("base", "v3", "bbb")
        assertTrue(a != b)
    }

    @Test
    fun `实际加载输入变化生成不同缓存指纹`() {
        val a = DexCacheScope.build("base", "v3", "aaa", loadedDex = "old")
        val b = DexCacheScope.build("base", "v3", "aaa", loadedDex = "new")
        assertTrue(a != b)
        assertTrue(a.startsWith("dexkit6|base|v3|paaa|d"))
    }

    @Test
    fun `补丁生效后才改变缓存指纹`() {
        val base = DexCacheScope.build("base", "v3", "")
        val patched = DexCacheScope.build("base", "v3", "aaa")
        assertTrue(base != patched)
        assertTrue(!base.contains("#pending"))
    }

    @Test
    fun `失配异常携带规则编号与原始签名`() {
        val error = DexResolveMismatchException("chat_quote", "Lk0;->O(13)Pair")
        assertEquals("chat_quote", error.ruleId)
        assertEquals("Lk0;->O(13)Pair", error.signature)
        assertTrue(error.message!!.contains("chat_quote"))
        val failure: Throwable = error
        assertTrue(failure is IllegalStateException)
    }
}
