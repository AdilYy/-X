package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 缓存指纹单测。 */
class DexCacheScopeTest {

    @Test
    fun `分区只包含解析器与宿主适配输入`() {
        assertEquals(
                "dexkit6|3220|host|v63@asset|ppatch|dloaded",
                DexCacheScope.build("3220|host", "v63@asset", "patch", "loaded")
        )
    }

    @Test
    fun `宿主 dex 内容变化时分区变化`() {
        assertNotEquals(
                DexCacheScope.build("3220|old", "v63", "patch", "loaded"),
                DexCacheScope.build("3220|new", "v63", "patch", "loaded")
        )
    }

    @Test
    fun `规则版本更新时分区变化`() {
        assertNotEquals(
                DexCacheScope.build("host", "v63", "patch", "loaded"),
                DexCacheScope.build("host", "v64", "patch", "loaded")
        )
    }

    @Test
    fun `解析器语义更新时分区变化`() {
        assertNotEquals(
                DexCacheScope.build("host", "v63", "patch", resolverVersion = 1),
                DexCacheScope.build("host", "v63", "patch", resolverVersion = 2)
        )
    }

    @Test
    fun `指纹不再带补丁挂起标记`() {
        val scope = DexCacheScope.build("3220|1|2", "v1@asset", "")
        assertEquals("dexkit6|3220|1|2|v1@asset|p", scope)
        assertTrue(!scope.contains("#pending"))
    }

    @Test
    fun `实际 dex 更新只替换输入段并保留宿主与解析器版本`() {
        val base = DexCacheScope.build("3220|1|2", "v1@asset", "patch", "old")
        val updated = DexCacheScope.withLoadedDex(base, "new")
        assertEquals(DexCacheScope.build("3220|1|2", "v1@asset", "patch", "new"), updated)
        assertNotEquals(base, updated)
    }
}
