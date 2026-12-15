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

    fun openExisting(scope: String): Bucket? = prepare(scope, force = false, readOnly = true)

    fun open(scope: String, force: Boolean): Bucket? = prepare(scope, force, readOnly = false)

    private fun prepare(scope: String, force: Boolean, readOnly: Boolean): Bucket? = safely(null) {
        val id = scopeId(scope)
        storage.transaction {
            val meta = storage.read(META + id)
            if (readOnly && meta == null) return@transaction null
            val prefix = "$DATA$id:${meta?.substringBefore(':')}:"
            val values = if (force || meta == null) emptyMap()
                else storage.stringsWithPrefix(prefix).mapKeys { it.key.removePrefix(prefix) }
            Bucket(id, meta, values, readOnly, force)
        }
    }

    /** 单次解析快照，仅完整且通过验证的结果可以发布。 */
    inner class Bucket internal constructor(
            private val id: String, private val original: String?, initial: Map<String, String>,
            private val readOnly: Boolean, private val force: Boolean
    ) : DexCacheStore {
        private val values = initial.toMutableMap()
        private var published = false
        private var changed = force || original == null

        @Synchronized override fun read(key: String): String? = values[key]
        @Synchronized override fun snapshot(): Map<String, String> = values.toMap()
        @Synchronized override fun write(key: String, value: String?) {
            if (readOnly || published || values[key] == value) return
            if (value == null) values.remove(key) else values[key] = value
            changed = true
        }

        @Synchronized fun markReady(): Boolean {
            if (readOnly) return false
            if (published) return true
            return safely(false) {
                storage.transaction {
                    val index = storage.stringsWithPrefix(META)
                    if (index[META + id] != original) return@transaction false
                    if (original == null && index.size >= MAX_BUCKETS) {
                        val victim = index.minBy { sequence(it.value) }.key.removePrefix(META)
                        storage.write(META + victim, null)
                        storage.deletePrefix("$DATA$victim:")
                    }
                    val generation = if (changed) UUID.randomUUID().toString() else original!!.substringBefore(':')
                    if (changed || READY !in values) {
                        storage.deletePrefix("$DATA$id:")
                        val prefix = "$DATA$id:$generation:"
                        for ((key, value) in values) storage.write(prefix + key, value)
                        storage.write(prefix + READY, "1")
                    }
                    val order = (index.values.maxOfOrNull(::sequence) ?: 0L) + 1
                    storage.write(META + id, "$generation:$order")
                    true
                }.also { published = it }
            }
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
