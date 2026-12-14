package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class ProfileRowsTest {
    private class Row(val q: String, val h: String = q)

    private open class Screen {
        val keys = mutableListOf("native", "moments", "more")
        private val rows = keys.associateWith { Row(it, if (it == "moments") "朋友圈" else it) }.toMutableMap()
        var refreshes = 0
        fun getCount() = keys.size
        fun getItem(index: Int) = rows.getValue(keys[index])
        fun d(row: Row, position: Int) {
            check(row.q !in keys)
            keys.add(position, row.q)
            rows[row.q] = row
        }
        fun u(row: Row) = keys.remove(row.q)
        fun q() { refreshes++ }
    }

    private class OrderedScreen : Screen() { val e = keys }

    private val order = listOf(ProfileRows.PROFILE_ID_KEY, ProfileRows.REAL_NAME_TAIL_KEY,
            ProfileRows.GROUP_INVITER_KEY, ProfileRows.GROUP_HISTORY_KEY)

    @Test fun `不同开关组合和插入顺序都从朋友圈后连续补位`() {
        for (mask in 0..15) {
            val shown = order.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
            for (screen in listOf(OrderedScreen(), Screen())) {
                for (key in shown.asReversed()) assertTrue(ProfileRows.insertContact(screen, Row(key)))
                assertEquals(listOf("native", "moments") + shown + "more", screen.keys)
                assertTrue(ProfileRows.removeContact(screen, ProfileRows.GROUP_INVITER_KEY))
                assertEquals(listOf("native", "moments") + (shown - ProfileRows.GROUP_INVITER_KEY) + "more", screen.keys)
            }
        }
    }

    @Test fun `原生行插入和重排后仍紧邻历史且不重复刷新`() {
        for (screen in listOf(OrderedScreen(), Screen())) {
            order.forEach { assertTrue(ProfileRows.insertContact(screen, Row(it))) }
            screen.keys.add(3, screen.keys.removeAt(screen.keys.lastIndex))
            assertTrue(ProfileRows.order(screen))
            assertEquals(listOf("native", "moments") + order + "more", screen.keys)
            val before = screen.refreshes
            repeat(3) { assertTrue(ProfileRows.order(screen)) }
            assertEquals(before, screen.refreshes)
        }
    }
}
