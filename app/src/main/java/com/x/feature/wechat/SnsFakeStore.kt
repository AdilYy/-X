package com.x.feature.wechat

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

internal class SnsIdIndex {

    private val lock = Any()
    private val ids = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var loaded = false

    fun contains(id: String, load: () -> Set<String>): Boolean {
        ensureLoaded(load)
        return ids.contains(id)
    }

    fun snapshot(load: () -> Set<String>): Set<String> = synchronized(lock) {
        ensureLoadedLocked(load)
        HashSet(ids)
    }

    fun update(id: String, present: Boolean, load: () -> Set<String>, action: () -> Unit) {
        synchronized(lock) {
            ensureLoadedLocked(load)
            action()
            if (present) ids.add(id) else ids.remove(id)
        }
    }

    private fun ensureLoaded(load: () -> Set<String>) {
        if (loaded) return
        synchronized(lock) { ensureLoadedLocked(load) }
    }

    private fun ensureLoadedLocked(load: () -> Set<String>) {
        if (loaded) return
        ids.addAll(load())
        loaded = true
    }
}

/**
 * 朋友圈伪互动的本地账本：按 snsId 保存伪造的点赞人和评论，
 * 注入进 SnsObject 的节点靠这些记录识别、替换和清除。
 */
internal object SnsFakeStore {

    private const val PREFS = "x_fake_sns"

    /**
     * 有伪互动的 snsId 集合。SnsInfo 每反序列化一条都会问一次账本，
     * 直接读 SharedPreferences 每次都解析 JSON 太重，这里只做一次 key 快照。
     */
    private val knownIds = SnsIdIndex()

    /**
     * 假 wxId → 昵称。通讯录取名是列表渲染的热路径，命中后必须只查内存表。
     *
     * 第一次问的时候扫一遍磁盘账本把索引建全，之后靠 [write] 增量维护。
     */
    private val FAKE_NAMES = ConcurrentHashMap<String, String>()

    @Volatile
    private var fakeNamesLoaded = false

    /** 一条伪点赞。 */
    class Like(wxId: String?, displayName: String?) {
        val wxId: String = wxId ?: ""
        val displayName: String = displayName ?: ""
    }

    /** 一条伪评论。 */
    class Comment(
            id: String?,
            authorWxId: String?,
            authorName: String?,
            content: String?,
            createTimeMillis: Long
    ) {
        val id: String = id ?: ""
        val authorWxId: String = authorWxId ?: ""
        val authorName: String = authorName ?: ""
        val content: String = content ?: ""
        val createTimeMillis: Long = createTimeMillis
    }

    /** 一条动态上的全部伪互动。 */
    class Entry {
        val likes = ArrayList<Like>()
        val comments = ArrayList<Comment>()

        /** 账本是否为空。 */
        fun isEmpty(): Boolean = likes.isEmpty() && comments.isEmpty()
    }

    /** 该动态是否有伪互动账本；热路径（SnsInfo 反序列化）只查内存集合。 */
    fun has(context: Context?, snsId: String?): Boolean {
        if (context == null || snsId.isNullOrEmpty()) return false
        return knownIds.contains(snsId) { prefs(context).all.keys }
    }

    /** 当前账本里的全部 snsId（快照副本）；设置页「清空」按它逐条清理。 */
    fun ids(context: Context?): Set<String> {
        if (context == null) return HashSet()
        return knownIds.snapshot { prefs(context).all.keys }
    }

    /** 账本里伪点赞（或伪评论）的总条数，设置页「清空全部」那一行直接显示它。 */
    fun total(context: Context?, likes: Boolean): Int {
        if (context == null) return 0
        var total = 0
        // all 已经把整张表读进内存，别再按 key 逐条 getString。
        for (value in prefs(context).all.values) {
            if (value !is String) continue
            val entry = parse(value)
            total += if (likes) entry.likes.size else entry.comments.size
        }
        return total
    }

    /** 读一条动态的账本。 */
    fun read(context: Context?, snsId: String?): Entry {
        if (context == null || snsId.isNullOrEmpty()) return Entry()
        return parse(prefs(context).getString(snsId, null))
    }

    /** 把一条账本 JSON 解析成 Entry；脏数据当空，别因为一行脏数据把长按菜单拖垮。 */
    private fun parse(raw: String?): Entry {
        val entry = Entry()
        if (raw.isNullOrEmpty()) return entry
        try {
            val root = JSONObject(raw)
            val likes = root.optJSONArray("likes")
            if (likes != null) {
                for (index in 0 until likes.length()) {
                    val item = likes.optJSONObject(index) ?: continue
                    val wxId = item.optString("w", "")
                    if (wxId.isNotEmpty()) {
                        entry.likes.add(Like(wxId, item.optString("n", "")))
                    }
                }
            }
            val comments = root.optJSONArray("comments")
            if (comments != null) {
                for (index in 0 until comments.length()) {
                    val item = comments.optJSONObject(index) ?: continue
                    val id = item.optString("i", "")
                    val content = item.optString("c", "")
                    if (id.isNotEmpty() && content.isNotEmpty()) {
                        entry.comments.add(
                                Comment(
                                        id,
                                        item.optString("w", ""),
                                        item.optString("n", ""),
                                        content,
                                        item.optLong("t", 0L)
                                )
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            // 账本损坏就当成空，别因为一行脏数据把长按菜单也拖垮。
        }
        return entry
    }



    /**
     * 假人 id 对应的昵称；不是假人返回 null。
     *
     * 微信取显示名会先查通讯录，假 id 查不到就显示「微信用户」。
     * 通讯录取名 Hook 命中假 id 时问这里要名字。
     */
    fun fakeName(context: Context?, wxId: String?): String? {
        if (!SnsFakePersonas.isFake(wxId)) return null
        if (!fakeNamesLoaded && context != null) {
            synchronized(SnsFakeStore::class.java) {
                if (!fakeNamesLoaded) {
                    for (value in prefs(context).all.values) {
                        if (value is String) register(parse(value))
                    }
                    fakeNamesLoaded = true
                }
            }
        }
        return FAKE_NAMES[wxId]
    }

    /** 写一条动态的账本；空账本等价于删除。 */
    @Synchronized
    fun write(context: Context?, snsId: String?, entry: Entry?): Boolean {
        if (context == null || snsId.isNullOrEmpty()) return false
        val present = entry != null && !entry.isEmpty()
        return try {
        knownIds.update(snsId, present, { prefs(context).all.keys }) {
            if (!present) {
                check(prefs(context).edit().remove(snsId).commit())
            } else {
                check(prefs(context).edit().putString(snsId, encode(entry)).commit())
                register(entry)
            }
        }
        true
        } catch (_: Throwable) { false }
    }

    private fun register(entry: Entry?) {
        if (entry == null) return
        for (like in entry.likes) {
            if (SnsFakePersonas.isFake(like.wxId) && like.displayName.isNotEmpty()) {
                FAKE_NAMES[like.wxId] = like.displayName
            }
        }
        for (comment in entry.comments) {
            if (SnsFakePersonas.isFake(comment.authorWxId) && comment.authorName.isNotEmpty()) {
                FAKE_NAMES[comment.authorWxId] = comment.authorName
            }
        }
    }

    @Throws(JSONException::class)
    private fun encode(entry: Entry): String {
        val likes = JSONArray()
        for (like in entry.likes) {
            likes.put(JSONObject().put("w", like.wxId).put("n", like.displayName))
        }
        val comments = JSONArray()
        for (comment in entry.comments) {
            comments.put(
                    JSONObject()
                            .put("i", comment.id)
                            .put("w", comment.authorWxId)
                            .put("n", comment.authorName)
                            .put("c", comment.content)
                            .put("t", comment.createTimeMillis)
            )
        }
        return JSONObject().put("likes", likes).put("comments", comments).toString()
    }

    private fun prefs(context: Context): SharedPreferences =
            com.x.data.XDataStore.preferences(context, PREFS)
}
