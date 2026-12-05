package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 解析缓存快照与批量提交单测。 */
class BufferedDexCacheTest {
    private class Store : DexCacheStore {
        val data = linkedMapOf<String, String>()
        var snapshots = 0
        var reads = 0
        var batches = 0
        var fail = false

        override fun read(key: String): String? {
            reads++
            return data[key]
        }

        override fun write(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }

        override fun snapshot(): Map<String, String> {
            snapshots++
            return data.toMap()
        }

        override fun writeAll(values: Map<String, String?>) {
            batches++
            check(!fail)
            super.writeAll(values)
        }
    }

    @Test
    fun `整轮缓存命中只读一次快照且不提交写入`() {
        val store = Store()
        repeat(67) { store.data["rule$it"] = "descriptor$it" }
        val cache = BufferedDexCache(store)
        repeat(67) {
            assertEquals("descriptor$it", cache.read("rule$it"))
            DexCacheState(cache).apply("rule$it", ResolveOutcome.HIT, false)
        }
        cache.flush()
        assertEquals(1, store.snapshots)
        assertEquals(0, store.reads)
        assertEquals(0, store.batches)
    }

    @Test
    fun `新增描述符和清理失败标记在一次批量提交中可见`() {
        val store = Store()
        store.data["rule|failed"] = "old"
        val cache = BufferedDexCache(store)
        repeat(67) { cache.write("rule$it", "descriptor$it") }
        DexCacheState(cache).apply("rule", ResolveOutcome.HIT, false)
        assertEquals("descriptor66", cache.read("rule66"))
        assertNull(cache.read("rule|failed"))
        assertEquals(mapOf("rule|failed" to "old"), store.data)
        cache.flush()
        assertEquals(1, store.batches)
        assertEquals(67, store.data.size)
        assertEquals("descriptor66", store.data["rule66"])
        cache.flush()
        assertEquals(1, store.batches)
    }

    @Test
    fun `提交抛错后待写数据可以重试`() {
        val store = Store()
        val cache = BufferedDexCache(store)
        cache.write("key", "value")
        store.fail = true
        assertTrue(runCatching { cache.flush() }.isFailure)
        store.fail = false
        cache.flush()
        assertEquals("value", store.data["key"])
        assertEquals(2, store.batches)
    }

    @Test
    fun `没有快照接口的存储也缓存读取和空结果`() {
        var reads = 0
        val cache = BufferedDexCache(object : DexCacheStore {
            override fun read(key: String): String? {
                reads++
                return if (key == "hit") "value" else null
            }
            override fun write(key: String, value: String?) {}
        })
        repeat(10) {
            assertEquals("value", cache.read("hit"))
            assertNull(cache.read("miss"))
        }
        assertEquals(2, reads)
    }
}
