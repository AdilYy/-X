package com.x.dex

import android.content.Context
import com.x.core.XLog
import com.x.data.XDataStore
import java.security.MessageDigest
import java.util.UUID

/** 本轮解析可读写的缓存桶。 */
interface DexCacheStore {
    fun read(key: String): String?
    fun write(key: String, value: String?)
    fun snapshot(): Map<String, String>? = null
    fun writeAll(values: Map<String, String?>) {
        for ((key, value) in values) write(key, value)
    }
    fun flush() {}
}

/** 宿主缓存分区的事务存储。 */
internal interface DexBucketStorage : DexCacheStore {
    fun <T> transaction(block: () -> T): T
    fun stringsWithPrefix(prefix: String): Map<String, String>
    fun deletePrefix(prefix: String)
}

/** 按环境指纹保留最多三个缓存桶。 */
internal class DexCachePool(private val storage: DexBucketStorage) {
    fun ready(scope: String): Boolean = safely(false) {
        val id = scopeId(scope)
        val generation = storage.read(META + id)?.substringBefore(':') ?: return@safely false
        storage.read("$DATA$id:$generation:$READY") != null
    }

    /**
     * 只读打开已存在的缓存桶。
     *
     * 降级进程不该改动桶索引：新建桶会在分区满时淘汰最久未访问的桶，
     * 可能正好淘汰主进程正在写的那个。
     */
    fun openExisting(scope: String): Bucket? = safely(null) {
        val id = scopeId(scope)
        val generation = storage.read(META + id)?.substringBefore(':') ?: return@safely null
        Bucket(id, generation)
    }

    fun open(scope: String, force: Boolean): Bucket? = safely(null) {
        val id = scopeId(scope)
        storage.transaction {
            val index = storage.stringsWithPrefix(META)
            val current = index[META + id]
            if (force && current == null && index.size >= MAX_BUCKETS) return@transaction null
            val generation = if (force || current == null) UUID.randomUUID().toString()
            else current.substringBefore(':')
            if (force && current != null) storage.deletePrefix("$DATA$id:")
            val sequence = (index.values.maxOfOrNull(::sequence) ?: 0L) + 1L
            storage.write(META + id, "$generation:$sequence")
            if (current == null && index.size >= MAX_BUCKETS) {
                val victim = index.entries.minBy { sequence(it.value) }.key.removePrefix(META)
                storage.write(META + victim, null)
                storage.deletePrefix("$DATA$victim:")
            }
            Bucket(id, generation)
        }
    }

    inner class Bucket internal constructor(private val id: String, private val generation: String) : DexCacheStore {
        private val prefix = "$DATA$id:$generation:"

        override fun read(key: String): String? = safely(null) { storage.read(prefix + key) }

        override fun write(key: String, value: String?) {
            safely(Unit) { writeAll(mapOf(key to value)) }
        }

        override fun snapshot(): Map<String, String> = safely(emptyMap()) {
            storage.transaction {
                if (storage.read(META + id)?.substringBefore(':') != generation) emptyMap()
                else storage.stringsWithPrefix(prefix).mapKeys { it.key.removePrefix(prefix) }
            }
        }

        override fun writeAll(values: Map<String, String?>) {
            if (values.isEmpty()) return
            storage.transaction {
                if (storage.read(META + id)?.substringBefore(':') != generation) return@transaction
                for ((key, value) in values) storage.write(prefix + key, value)
            }
        }

        fun markReady() {
            if (read(READY) == null) write(READY, "1")
        }
    }

    private fun sequence(value: String): Long = value.substringAfter(':').toLong()

    private fun scopeId(scope: String): String = MessageDigest.getInstance("SHA-256")
            .digest(scope.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private inline fun <T> safely(fallback: T, block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        XLog.w("X/Dex", "缓存访问失败：${error.message}")
        fallback
    }

    companion object {
        private const val MAX_BUCKETS = 3
        private const val META = "bucket-meta:"
        private const val DATA = "bucket-data:"
        private const val READY = "ready"

        fun from(context: Context, hostId: String): DexCachePool? = try {
            val prefs = XDataStore.databasePreferences(context, DexCacheScope.prefsName(hostId))
            DexCachePool(object : DexBucketStorage {
                override fun read(key: String) = prefs.getString(key, null)
                override fun write(key: String, value: String?) = prefs.putString(key, value)
                override fun <T> transaction(block: () -> T) = prefs.transaction(block)
                override fun stringsWithPrefix(prefix: String) = prefs.stringsWithPrefix(prefix)
                override fun deletePrefix(prefix: String) = prefs.deletePrefix(prefix)
            })
        } catch (error: Exception) {
            XLog.w("X/Dex", "缓存分区不可用：${error.message}")
            null
        }
    }
}

/** 解析结果分类。多候选未收敛单列一类，与「一个候选都没有」区分。 */
enum class ResolveOutcome {
    HIT,
    MISS,
    AMBIGUOUS,
    MISMATCH,
    QUERY_ERROR
}

/** 失败标记策略：只有确实找不到候选时才计时长。 */
object FailurePolicy {
    /** 连续失败 1、2、3 次及以后分别等待 30 分钟、6 小时、24 小时再重试。 */
    private val BACKOFF_MS = longArrayOf(
            30L * 60 * 1000,
            6L * 60 * 60 * 1000,
            24L * 60 * 60 * 1000
    )

    fun shouldMark(outcome: ResolveOutcome, recheck: Boolean): Boolean =
            !recheck && outcome == ResolveOutcome.MISS

    fun backoffMs(failures: Int): Long = BACKOFF_MS[(failures - 1).coerceIn(0, BACKOFF_MS.size - 1)]
}

/** 单个缓存桶的失败标记，记录连续失败次数与最近一次失败时间。 */
class DexCacheState(private val store: DexCacheStore?) {
    fun hasFailed(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val raw = store?.read(key + FAILED_SUFFIX) ?: return false
        val mark = parse(raw)
        if (mark == null) {
            store.write(key + FAILED_SUFFIX, null)
            return false
        }
        return now - mark.second < FailurePolicy.backoffMs(mark.first)
    }

    fun apply(key: String, outcome: ResolveOutcome, recheck: Boolean, now: Long = System.currentTimeMillis()) {
        if (outcome == ResolveOutcome.HIT) {
            if (store?.read(key + FAILED_SUFFIX) != null) store.write(key + FAILED_SUFFIX, null)
        } else if (FailurePolicy.shouldMark(outcome, recheck)) {
            val failures = (parse(store?.read(key + FAILED_SUFFIX))?.first ?: 0)
                    .coerceAtMost(Int.MAX_VALUE - 1) + 1
            store?.write(key + FAILED_SUFFIX, "$failures:$now")
        }
    }

    /** 连续失败次数，没有标记时为 0。 */
    fun failures(key: String): Int = parse(store?.read(key + FAILED_SUFFIX))?.first ?: 0

    /** 解析「次数:时间」，兼容只有时间戳的旧标记。 */
    private fun parse(raw: String?): Pair<Int, Long>? {
        if (raw.isNullOrEmpty()) return null
        val count = if (raw.contains(':')) raw.substringBefore(':').toIntOrNull() ?: return null else 1
        val stamp = (if (raw.contains(':')) raw.substringAfter(':') else raw).toLongOrNull() ?: return null
        if (count < 1 || stamp < 0) return null
        return count to stamp
    }

    private companion object {
        const val FAILED_SUFFIX = "|failed"
    }
}
