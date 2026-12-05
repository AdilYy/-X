package com.x.dex

/** 一轮解析的缓存快照与批量写入。 */
internal class BufferedDexCache(private val store: DexCacheStore) : DexCacheStore {
    private val snapshot = store.snapshot()?.toMutableMap()
    private val reads = HashMap<String, String?>()
    private val pending = LinkedHashMap<String, String?>()

    @Synchronized
    override fun read(key: String): String? {
        if (pending.containsKey(key)) return pending[key]
        snapshot?.let { return it[key] }
        if (!reads.containsKey(key)) reads[key] = store.read(key)
        return reads[key]
    }

    @Synchronized
    override fun write(key: String, value: String?) {
        if (read(key) == value) return
        pending[key] = value
    }

    @Synchronized
    override fun flush() {
        if (pending.isEmpty()) return
        store.writeAll(pending.toMap())
        for ((key, value) in pending) {
            if (value == null) snapshot?.remove(key) else snapshot?.put(key, value)
            reads[key] = value
        }
        pending.clear()
    }
}
