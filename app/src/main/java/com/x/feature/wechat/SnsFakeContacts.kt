package com.x.feature.wechat

import android.database.Cursor
import com.x.core.XLog
import java.lang.reflect.Method
import java.util.LinkedHashMap
import java.util.Locale

/** 通讯录读取，给「随机伪集赞」挑真人用。 */
internal object SnsFakeContacts {

    private const val TAG = "X/SnsFake"

    private val EMPTY = arrayOf<Array<String>>()

    /** 通讯录结果短时间内复用，连续点几次伪集赞不必每次都扫全表。 */
    private const val CACHE_TTL_MS = 60_000L

    @Volatile
    private var cached: Array<Array<String>>? = null

    @Volatile
    private var cachedAt = 0L

    /** 系统号 / 公众号 / 群聊这些不该出现在候选里。 */
    private val EXCLUDED = arrayOf(
            "filehelper", "fmessage", "medianote", "weixin", "newsapp", "notifymessage",
            "qqmail", "tmessage", "floatbottle", "qmessage", "officialaccounts", "mphelper",
            "weibo", "qqsync", "facebook", "twitter", "linkedin", "gmail", "googlegroups"
    )

    /** 返回 [wxId, 显示名]；读不到给空数组。 */
    fun load(loader: ClassLoader?): Array<Array<String>> {
        val start = System.currentTimeMillis()
        val reused = cached
        if (reused != null && start - cachedAt < CACHE_TTL_MS) return reused
        val storage = SnsFakeSupport.contactsStorage()
        if (storage == null) {
            XLog.w(TAG, "取联系人存储失败")
            return EMPTY
        }
        val attempts = LinkedHashMap<String, Array<Array<String>>?>()
        attempts["W()"] = fromQuery(storage, "W", 4)
        attempts["U()"] = fromQuery(storage, "U", 5)
        attempts["Q()"] = fromList(storage)
        attempts["r()"] = fromCursor(storage, "r")
        attempts["D()"] = fromCursor(storage, "D")
        attempts["K()"] = fromCursor(storage, "K")
        var best: Array<Array<String>>? = null
        var hit = "无"
        val detail = StringBuilder()
        for ((label, rows) in attempts) {
            detail.append(label).append('=').append(rows?.size ?: 0).append(' ')
            if (rows != null && (best == null || rows.size > best.size)) {
                best = rows
                hit = label
            }
        }
        if (best == null) {
            XLog.w(TAG, "四个入口都没读出好友：$detail")
            return EMPTY
        }
        // 有备注或昵称的才是看得见名字的联系人，排到前面；只有 wxId 的留着补位，
        // 免得伪集赞先挑到一串 wxid_ 开头的名字。
        val named = best.count { it[1] != it[0] }
        best.sortBy { if (it[1] == it[0]) 1 else 0 }
        XLog.i(
                TAG,
                "通讯录入口 $detail→ 选用 $hit，好友候选 ${best.size} 个" +
                        "（有名字 $named），用时 ${System.currentTimeMillis() - start}ms"
        )
        cached = best
        cachedAt = System.currentTimeMillis()
        return best
    }

    /** Q() 的元素可能是 String，也可能是 Contact 对象。 */
    private fun fromList(storage: Any): Array<Array<String>>? {
        return try {
            val method = method(storage.javaClass, "Q") ?: return null
            method.isAccessible = true
            val value = method.invoke(storage)
            if (value !is List<*>) {
                XLog.w(TAG, "Q() 不是 List: ${value?.javaClass}")
                return null
            }
            XLog.i(TAG, "Q() 返回 ${value.size} 项")
            if (value.isEmpty()) return null
            val out = ArrayList<Array<String>>()
            val seen = HashSet<String>()
            for (item in value) {
                if (item is CharSequence) {
                    add(out, seen, item.toString(), "")
                } else if (item != null) {
                    add(out, seen, text(item, "username"), displayName(item))
                }
            }
            if (out.isEmpty()) null else out.toTypedArray()
        } catch (throwable: Throwable) {
            XLog.w(TAG, "Q() 失败：$throwable")
            null
        }
    }

    private fun fromCursor(storage: Any, name: String): Array<Array<String>>? {
        var cursor: Cursor? = null
        return try {
            val method = method(storage.javaClass, name) ?: return null
            method.isAccessible = true
            val value = method.invoke(storage)
            if (value !is Cursor) return null
            cursor = value
            readCursor("$name()", value)
        } catch (throwable: Throwable) {
            XLog.w(TAG, "$name() 失败：$throwable")
            null
        } finally {
            close(cursor)
        }
    }

    /**
     * 联系人表的整表查询口，参数形态是「列名 + 条件 + 分组 + 参数」：
     * W 是四参，U 多一个 having 是五参，版本之间可能只留一个。
     */
    private fun fromQuery(storage: Any, name: String, count: Int): Array<Array<String>>? {
        var cursor: Cursor? = null
        return try {
            var target: Method? = null
            for (candidate in storage.javaClass.declaredMethods) {
                if (candidate.name != name) continue
                val types = candidate.parameterTypes
                if (types.size != count) continue
                if (types[0] != Array<String>::class.java) continue
                if (types[1] != String::class.java) continue
                if (types[2] != String::class.java) continue
                if (count == 5 && types[3] != String::class.java) continue
                if (!List::class.java.isAssignableFrom(types[count - 1])) continue
                target = candidate
                break
            }
            if (target == null) return null
            target.isAccessible = true
            val columns = arrayOf("username", "conRemark", "nickname")
            val value = if (count == 5) {
                target.invoke(storage, columns, "1=1", null, null, null)
            } else {
                target.invoke(storage, columns, "1=1", null, null)
            }
            if (value !is Cursor) return null
            cursor = value
            readCursor("$name()", value)
        } catch (throwable: Throwable) {
            XLog.w(TAG, "$name() 查询失败：${XLog.errorType(throwable)}")
            null
        } finally {
            close(cursor)
        }
    }

    private fun readCursor(name: String, cursor: Cursor): Array<Array<String>>? {
        val idIndex = cursor.getColumnIndex("username")
        if (idIndex < 0) {
            XLog.w(TAG, "$name 列不对：" + cursor.columnNames.contentToString())
            return null
        }
        val remarkIndex = cursor.getColumnIndex("conRemark")
        val nickIndex = cursor.getColumnIndex("nickname")
        val out = ArrayList<Array<String>>()
        val seen = HashSet<String>()
        while (cursor.moveToNext()) {
            val wxId = cursor.getString(idIndex)
            var display = if (remarkIndex < 0) null else cursor.getString(remarkIndex)
            if (display.isNullOrEmpty()) {
                display = if (nickIndex < 0) null else cursor.getString(nickIndex)
            }
            add(out, seen, wxId, display)
        }
        return if (out.isEmpty()) null else out.toTypedArray()
    }

    private fun close(cursor: Cursor?) {
        if (cursor == null) return
        try {
            cursor.close()
        } catch (_: Throwable) {
            // 关不掉也不影响结果
        }
    }

    private fun method(type: Class<*>, name: String): Method? {
        try {
            return type.getDeclaredMethod(name)
        } catch (_: Throwable) {
            // 换 public 入口再试
        }
        return try {
            type.getMethod(name)
        } catch (_: Throwable) {
            null
        }
    }

    private fun add(
            out: MutableList<Array<String>>,
            seen: MutableSet<String>,
            wxId: String?,
            name: String?
    ) {
        if (wxId == null) return
        val id = wxId.trim()
        if (id.isEmpty() || excluded(id) || !seen.add(id)) return
        val display = name?.trim() ?: ""
        out.add(arrayOf(id, if (display.isEmpty()) id else display))
    }

    private fun displayName(contact: Any): String {
        var name = text(contact, "conRemark")
        if (name.isEmpty()) name = text(contact, "nickname")
        return name
    }

    /** 字段全被混淆成短名，只能按名字片段找 String 字段。 */
    private fun text(target: Any, keyword: String): String {
        val lower = keyword.lowercase(Locale.ROOT)
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (field.type != String::class.java) continue
                if (!field.name.lowercase(Locale.ROOT).contains(lower)) continue
                try {
                    field.isAccessible = true
                    val value = field.get(target)
                    if (value is String && value.isNotEmpty()) return value.trim()
                } catch (_: Throwable) {
                    // 换下一个字段
                }
            }
            current = current.superclass
        }
        return ""
    }

    private fun excluded(wxId: String): Boolean {
        val lower = wxId.lowercase(Locale.ROOT)
        if (lower.endsWith("@chatroom") || lower.startsWith("gh_")) return true
        for (item in EXCLUDED) {
            if (lower == item) return true
        }
        return false
    }
}
