package com.x.feature.wechat

import android.view.MenuItem
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class SharedMenuTest {
    @Test fun `长按快照在重绑后保持原目标并在二十秒后失效`() {
        var now = 100L
        val snapshot = MenuSnapshot<String>(now = { now })
        snapshot.capture("first")
        now += 20_000
        assertEquals("first", snapshot.current())
        now++
        assertNull(snapshot.current())
        now = 100
        assertNull(snapshot.current())
    }

    @Test fun `新菜单无目标和回滚均可清除旧快照`() {
        val snapshot = MenuSnapshot<String>()
        snapshot.capture("old")
        snapshot.capture(null)
        assertNull(snapshot.current())
        snapshot.capture("new")
        assertEquals("new", snapshot.current())
    }

    @Test fun `编辑先关闭菜单再执行业务且宿主只执行一次`() {
        val events = mutableListOf<String>()
        assertEquals("native", ChatMenuDispatch.run(true,
                { events.add("close"); "native" }, { events.add("edit"); false }))
        assertEquals(listOf("close", "edit"), events)
        events.clear()
        assertNull(ChatMenuDispatch.run(true,
                { events.add("close"); error("host") }, { events.add("edit"); true }))
        assertEquals(listOf("close", "edit"), events)
    }

    @Test fun `普通动作处理后拦截而失败时只放行一次`() {
        var calls = 0
        assertNull(ChatMenuDispatch.run(false, { calls++; "host" }, { true }))
        assertEquals(0, calls)
        assertEquals("host", ChatMenuDispatch.run(false, { calls++; "host" }, { error("action") }))
        assertEquals(1, calls)
    }

    class Menu {
        val items = mutableListOf<MenuItem>()
        fun size(): Int = items.size
        fun getItem(index: Int): MenuItem = items[index]
        fun findItem(id: Int): MenuItem? = items.firstOrNull { it.itemId == id }
        fun add(group: Int, id: Int, order: Int, title: CharSequence): MenuItem {
            val item = Proxy.newProxyInstance(MenuItem::class.java.classLoader,
                    arrayOf(MenuItem::class.java)) { proxy, method, args ->
                when (method.name) {
                    "getTitle" -> title
                    "getItemId" -> id
                    "getGroupId" -> group
                    "getOrder" -> order
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.get(0)
                    else -> null
                }
            } as MenuItem
            items.add(item)
            return item
        }
    }

    @Test fun `修改紧跟复读且未开复读时置首并不重复添加`() {
        val menu = Menu()
        menu.add(7, 1, 1, "复制")
        MenuSupport.attach(menu, null, 2, 2, "复读", moveToFront = true)
        val edit = MenuSupport.attach(menu, null, 3, 3, "修改", moveAfter = "复读", fallbackToFront = true)
        assertEquals(listOf("复读", "修改", "复制"), menu.items.map { it.title.toString() })
        assertSame(edit, MenuSupport.attach(menu, null, 3, 3, "修改"))
        val withoutRepeat = Menu()
        withoutRepeat.add(7, 1, 1, "复制")
        MenuSupport.attach(withoutRepeat, null, 3, 3, "修改", moveAfter = "复读", fallbackToFront = true)
        assertEquals(listOf("修改", "复制"), withoutRepeat.items.map { it.title.toString() })
    }
}
