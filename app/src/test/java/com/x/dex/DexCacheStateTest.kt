package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内存缓存存储。 */
private class MemoryStore : DexBucketStorage {
    val data = HashMap<String, String>()
    var transactions = 0

    override fun read(key: String): String? = data[key]

    override fun write(key: String, value: String?) {
        if (value == null) data.remove(key) else data[key] = value
    }

    override fun <T> transaction(block: () -> T): T = synchronized(data) {
        transactions++
        block()
    }
    override fun stringsWithPrefix(prefix: String) = data.filterKeys { it.startsWith(prefix) }
    override fun deletePrefix(prefix: String) { data.keys.removeAll { it.startsWith(prefix) } }
}

/** 缓存状态单测。 */
class DexCacheStateTest {

    @Test fun `晚到的扫描不能覆盖其他进程已发布的结果`() {
        val pool = DexCachePool(MemoryStore())
        val late = pool.open("current", true)!!
        val fresh = pool.open("current", true)!!
        fresh.write("k", "new")
        assertTrue(fresh.markReady())
        late.write("k", "old")
        assertFalse(late.markReady())
        assertEquals("new", pool.openExisting("current")!!.read("k"))
    }

    private val now = 1_800_000_000_000L

    @Test
    fun `不同补丁各自保留描述符失败标记和完成状态`() {
        val storage = MemoryStore()
        val main = DexCachePool(storage)
        val otherProcess = DexCachePool(storage)
        val base = main.open("base", false)!!
        base.write("key", "descriptor")
        DexCacheState(base).apply("miss", ResolveOutcome.MISS, false, now)
        base.markReady()
        val patched = otherProcess.open("patched", false)!!
        assertNull(patched.read("key"))
        assertFalse(DexCacheState(patched).hasFailed("miss", now))
        assertFalse(otherProcess.ready("patched"))
        assertTrue(otherProcess.ready("base"))
        val back = otherProcess.open("base", false)!!
        assertEquals("descriptor", back.read("key"))
        assertTrue(DexCacheState(back).hasFailed("miss", now))
    }

    @Test
    fun `第四个环境只淘汰最久未访问的完整缓存桶`() {
        val storage = MemoryStore()
        val pool = DexCachePool(storage)
        val a = pool.open("a", false)!!
        val b = pool.open("b", false)!!
        val c = pool.open("c", false)!!
        for (bucket in listOf(a, b, c)) {
            bucket.write("key", "hit")
            DexCacheState(bucket).apply("miss", ResolveOutcome.MISS, false, now)
            bucket.markReady()
        }
        pool.open("a", false)!!.markReady()
        pool.open("d", false)!!.markReady()
        assertTrue(pool.ready("a"))
        assertTrue(pool.ready("c"))
        assertFalse(pool.ready("b"))
        assertNull(pool.openExisting("b"))
        b.write("key", "late")
        b.markReady()
        assertNull(pool.openExisting("b"))
        assertFalse(pool.ready("b"))
        assertEquals(3, storage.stringsWithPrefix("bucket-meta:").size)
    }

    @Test
    fun `强制重查仅重置当前桶并隔离旧扫描写入`() {
        val storage = MemoryStore()
        val pool = DexCachePool(storage)
        val historical = pool.open("old", false)!!
        val active = pool.open("current", false)!!
        for (bucket in listOf(historical, active)) {
            bucket.write("key", "hit")
            DexCacheState(bucket).apply("miss", ResolveOutcome.MISS, false, now)
            bucket.markReady()
        }
        val refresh = DexCachePool(storage).open("current", true)!!
        active.write("key", "stale")
        active.markReady()
        assertTrue(pool.ready("current"))
        assertEquals("hit", pool.openExisting("current")!!.read("key"))
        assertNull(refresh.read("key"))
        assertFalse(DexCacheState(refresh).hasFailed("miss", now))
        assertTrue(pool.ready("old"))
        assertEquals("hit", historical.read("key"))
        assertTrue(DexCacheState(historical).hasFailed("miss", now))
        refresh.write("key", "fresh")
        refresh.markReady()
        assertTrue(pool.ready("current"))
        assertEquals("fresh", pool.open("current", false)!!.read("key"))
    }

    @Test
    fun `当前桶已被淘汰且分区已满时强制重查不挤掉历史缓存`() {
        val storage = MemoryStore()
        val pool = DexCachePool(storage)
        for (scope in listOf("a", "b", "c")) pool.open(scope, false)!!.markReady()
        val before = storage.data.toMap()
        val staged = pool.open("evicted", true)!!
        staged.write("key", "new")
        assertEquals(before, storage.data)
        assertTrue(staged.markReady())
        assertTrue(pool.ready("evicted"))
        assertFalse(pool.ready("a"))
    }

    @Test
    fun `降级只读打开不创建新桶也不淘汰已有缓存`() {
        val storage = MemoryStore()
        val pool = DexCachePool(storage)
        for (scope in listOf("a", "b", "c")) pool.open(scope, false)!!.markReady()
        val before = storage.data.toMap()
        assertNull(pool.openExisting("missing"))
        assertEquals(before, storage.data)
        val existing = pool.openExisting("a")!!
        existing.write("key", "hit")
        assertNull(pool.openExisting("a")!!.read("key"))
        assertTrue(pool.ready("a"))
    }

    @Test
    fun `未命中写入带时间戳的失败标记`() {
        val store = MemoryStore()
        DexCacheState(store).apply("key", ResolveOutcome.MISS, false, now)
        assertEquals("1:$now", store.data["key|failed"])
    }

    @Test
    fun `多候选不写失败标记`() {
        val store = MemoryStore()
        DexCacheState(store).apply("key", ResolveOutcome.AMBIGUOUS, false, now)
        assertFalse(store.data.containsKey("key|failed"))
    }

    @Test
    fun `反解失配不写失败标记`() {
        val store = MemoryStore()
        DexCacheState(store).apply("key", ResolveOutcome.MISMATCH, false, now)
        assertFalse(store.data.containsKey("key|failed"))
    }

    @Test
    fun `查询异常不写失败标记`() {
        val store = MemoryStore()
        DexCacheState(store).apply("key", ResolveOutcome.QUERY_ERROR, false, now)
        assertFalse(store.data.containsKey("key|failed"))
    }

    @Test
    fun `重查模式不写失败标记`() {
        val store = MemoryStore()
        DexCacheState(store).apply("key", ResolveOutcome.MISS, true, now)
        assertFalse(store.data.containsKey("key|failed"))
    }

    @Test
    fun `命中清除历史失败标记`() {
        val store = MemoryStore()
        store.write("key|failed", now.toString())
        DexCacheState(store).apply("key", ResolveOutcome.HIT, false, now)
        assertFalse(store.data.containsKey("key|failed"))
    }

    @Test
    fun `旧时间戳标记首次退避内有效`() {
        val store = MemoryStore()
        store.write("key|failed", now.toString())
        assertTrue(DexCacheState(store).hasFailed("key", now + 1000L))
    }

    @Test
    fun `失败标记到期放行并保留连续失败计数`() {
        val store = MemoryStore()
        store.write("key|failed", now.toString())
        val ttl = 3L * 24 * 60 * 60 * 1000
        assertFalse(DexCacheState(store).hasFailed("key", now + ttl + 1L))
        assertTrue(store.data.containsKey("key|failed"))
        assertEquals(1, DexCacheState(store).failures("key"))
    }

    @Test
    fun `损坏失败标记清除后放行`() {
        val store = MemoryStore()
        store.write("key|failed", "broken")
        assertFalse(DexCacheState(store).hasFailed("key", now))
        assertFalse(store.data.containsKey("key|failed"))
    }

    @Test
    fun `无失败标记时直接放行`() {
        assertFalse(DexCacheState(MemoryStore()).hasFailed("key", now))
    }

    @Test
    fun `缓冲写入不能污染强制重置后的新缓存桶`() {
        val storage = MemoryStore()
        val pool = DexCachePool(storage)
        val active = pool.open("current", false)!!
        active.write("key", "old")
        val buffered = BufferedDexCache(active)
        buffered.write("key", "late")
        buffered.write("extra", "late")
        val fresh = pool.open("current", true)!!
        fresh.write("key", "new")
        fresh.markReady()

        buffered.flush()

        val reopened = pool.openExisting("current")!!
        assertEquals("new", reopened.read("key"))
        assertNull(reopened.read("extra"))
        assertTrue(pool.ready("current"))
    }

    @Test
    fun `六十七条新描述符只提交一个数据事务`() {
        val storage = MemoryStore()
        val bucket = DexCachePool(storage).open("current", false)!!
        val cache = BufferedDexCache(bucket)
        storage.transactions = 0
        repeat(67) { cache.write("rule$it", "descriptor$it") }
        cache.flush()
        bucket.markReady()
        assertEquals(1, storage.transactions)
        assertEquals("descriptor66", bucket.read("rule66"))
    }

    @Test
    fun `热缓存的一轮解析不产生数据写事务`() {
        val storage = MemoryStore()
        val bucket = DexCachePool(storage).open("current", false)!!
        repeat(67) { bucket.write("rule$it", "descriptor$it") }
        bucket.markReady()
        val cache = BufferedDexCache(bucket)
        storage.transactions = 0
        repeat(67) {
            assertEquals("descriptor$it", cache.read("rule$it"))
            DexCacheState(cache).apply("rule$it", ResolveOutcome.HIT, false)
        }
        cache.flush()
        bucket.markReady()
        assertEquals(0, storage.transactions)
    }

    @Test
    fun `连续失败按 30 分钟 6 小时 24 小时退避`() {
        val storage = MemoryStore()
        val bucket = DexCachePool(storage).open("base", false)!!
        val state = DexCacheState(bucket)
        val minute = 60_000L
        assertEquals(30 * minute, FailurePolicy.backoffMs(1))
        assertEquals(6 * 60 * minute, FailurePolicy.backoffMs(2))
        assertEquals(24 * 60 * minute, FailurePolicy.backoffMs(3))
        assertEquals(24 * 60 * minute, FailurePolicy.backoffMs(9))
        state.apply("miss", ResolveOutcome.MISS, false, now)
        assertTrue(state.hasFailed("miss", now + 29 * minute))
        val second = now + 30 * minute
        assertFalse(state.hasFailed("miss", second))
        state.apply("miss", ResolveOutcome.MISS, false, second)
        assertEquals(2, state.failures("miss"))
        assertTrue(state.hasFailed("miss", second + 6 * 60 * minute - 1))
        val third = second + 6 * 60 * minute
        assertFalse(state.hasFailed("miss", third))
        state.apply("miss", ResolveOutcome.MISS, false, third)
        assertEquals(3, state.failures("miss"))
        assertTrue(state.hasFailed("miss", third + 23 * 60 * minute))
        assertFalse(state.hasFailed("miss", third + 24 * 60 * minute))
        assertEquals(3, state.failures("miss"))
        state.apply("miss", ResolveOutcome.HIT, false, third + 24 * 60 * minute)
        assertEquals(0, state.failures("miss"))
    }

    @Test
    fun `命中后清除失败计数`() {
        val storage = MemoryStore()
        val bucket = DexCachePool(storage).open("base", false)!!
        val state = DexCacheState(bucket)
        state.apply("miss", ResolveOutcome.MISS, false, now)
        state.apply("miss", ResolveOutcome.MISS, false, now)
        assertEquals(2, state.failures("miss"))
        state.apply("miss", ResolveOutcome.HIT, false, now)
        assertEquals(0, state.failures("miss"))
        assertFalse(state.hasFailed("miss", now))
    }

    @Test
    fun `旧格式时间戳标记按一次失败处理`() {
        val storage = MemoryStore()
        val bucket = DexCachePool(storage).open("base", false)!!
        bucket.write("miss|failed", now.toString())
        val state = DexCacheState(bucket)
        assertEquals(1, state.failures("miss"))
        assertTrue(state.hasFailed("miss", now + 60_000L))
    }
}
