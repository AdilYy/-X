package com.x.data

/**
 * 列表渲染时算出的动态状态标记，供详情页直接取用。
 *
 * 详情页只有一条动态，拿不到列表查询的可见范围上下文，
 * 从列表点进来时沿用列表里算好的结论。结论超过有效期就作废，
 * 避免动态后来恢复可见、又没刷新列表时一直挂着旧标记。
 */
object SnsMarkStore {

    /** 最多记住多少条，超出后淘汰最早写入的。 */
    private const val CAPACITY = 2_000

    /** 结论的有效期：超过这个时长就不再沿用。 */
    private const val TTL_MS = 10 * 60 * 1000L

    private class Entry(val marked: Boolean, val at: Long)

    private val marks = object : LinkedHashMap<Long, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Entry>): Boolean =
                size > CAPACITY
    }

    /** 记录结论所属的登录账号，换号后旧结论整体作废。 */
    private var owner = ""

    /** 绑定当前登录账号，账号变化时清空已有结论。 */
    fun bindOwner(wxid: String) {
        if (wxid.isEmpty()) return
        synchronized(marks) {
            if (owner == wxid) return
            owner = wxid
            marks.clear()
        }
    }

    /** 记录某条动态是否因可见范围需要标记。 */
    fun record(snsId: Long, marked: Boolean) {
        synchronized(marks) {
            marks[snsId] = Entry(marked, System.currentTimeMillis())
        }
    }

    /** 移除某条动态的缓存状态。 */
    fun remove(snsId: Long) {
        synchronized(marks) { marks.remove(snsId) }
    }

    /** 取列表里算好的状态，没有记录或已过期时返回 null。 */
    fun markOf(snsId: Long): Boolean? = synchronized(marks) {
        val entry = marks[snsId] ?: return null
        if (System.currentTimeMillis() - entry.at > TTL_MS) {
            marks.remove(snsId)
            return null
        }
        entry.marked
    }
}
