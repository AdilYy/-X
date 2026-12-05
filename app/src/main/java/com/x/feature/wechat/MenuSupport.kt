package com.x.feature.wechat

import android.view.Menu
import android.view.MenuItem
import android.view.View
import java.lang.reflect.Field

private val INT_TYPE: Class<*> = java.lang.Integer.TYPE
private val CHAR_SEQUENCE_TYPE: Class<*> = CharSequence::class.java

/** 长按菜单注入。 */
object MenuSupport {

    /** 取菜单对象。 */
    fun menuOf(args: List<*>): Any? {
        val typed = args.firstOrNull { it is Menu }
        if (typed != null) return typed
        return args.firstOrNull { candidate ->
            candidate != null && candidate !is View &&
                    (hasMethod(candidate, "add") || hasMethod(candidate, "c"))
        }
    }

    /** 取视图对象。 */
    fun viewOf(args: List<*>): View? = args.firstOrNull { it is View } as? View

    /** 取菜单项编号。 */
    fun itemId(args: List<*>): Int? {
        val item = args.firstOrNull { it is MenuItem } as? MenuItem
        if (item != null) return item.itemId
        val raw = args.firstOrNull { it is Number } as? Number
        return raw?.toInt()
    }

    /** 按标题找菜单项。 */
    fun findByTitle(menu: Any?, title: String): MenuItem? {
        if (menu == null) return null
        val size = size(menu)
        for (index in 0 until size) {
            val item = getItem(menu, index)
            if (item is MenuItem && title == item.title?.toString()) return item
        }
        return null
    }

    /** 菜单是否已有同名项。 */
    fun hasTitle(menu: Any?, title: String): Boolean = findByTitle(menu, title) != null

    /** 菜单标题列表。 */
    fun titles(menu: Any?): String {
        val result = ArrayList<String>()
        val size = size(menu)
        for (index in 0 until size) {
            val item = getItem(menu, index)
            if (item is MenuItem) result.add(item.title?.toString().orEmpty())
        }
        return result.toString()
    }

    /** 取菜单分组号。 */
    fun groupId(menu: Any?): Int {
        if (menu == null) return 0
        val first = if (size(menu) > 0) getItem(menu, 0) else null
        return (first as? MenuItem)?.groupId ?: 0
    }

    /** 追加菜单项并设置图标，可按标题调整位置。 */
    fun attach(
            menu: Any?,
            view: View?,
            itemId: Int,
            order: Int,
            title: String,
            iconNames: List<String> = emptyList(),
            iconKind: MenuIconKind? = null,
            moveToFront: Boolean = false,
            moveAfter: String? = null,
            moveBefore: String? = null,
            fallbackToFront: Boolean = false,
            group: Int? = null
    ): MenuItem? {
        if (menu == null) return null
        val existing = findByTitle(menu, title)
        if (existing != null) return existing
        val realGroup = group ?: groupId(menu)
        val iconRes = iconResId(view, iconNames)
        var item: Any? = null
        if (iconRes != 0) {
            item = invoke(
                    menu, "c",
                    arrayOf(INT_TYPE, INT_TYPE, INT_TYPE, CHAR_SEQUENCE_TYPE, INT_TYPE),
                    arrayOf<Any?>(realGroup, itemId, order, title, iconRes)
            )
            if (item !is MenuItem) item = findItemById(menu, itemId)
        }
        if (item == null) {
            item = invoke(
                    menu, "add",
                    arrayOf(INT_TYPE, INT_TYPE, INT_TYPE, CHAR_SEQUENCE_TYPE),
                    arrayOf<Any?>(realGroup, itemId, order, title)
            )
        }
        if (item == null) {
            item = invoke(
                    menu, "c",
                    arrayOf(INT_TYPE, INT_TYPE, INT_TYPE, CHAR_SEQUENCE_TYPE, INT_TYPE),
                    arrayOf<Any?>(realGroup, itemId, order, title, 0)
            )
        }
        if (item !is MenuItem) return null
        applyIcon(item, iconRes, iconNames, iconKind)
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        when {
            moveToFront -> moveToFront(menu, item)
            moveBefore != null -> {
                if (!moveBeforeTitle(menu, item, moveBefore) && fallbackToFront) {
                    moveToFront(menu, item)
                }
            }
            moveAfter != null -> {
                if (!moveAfterTitle(menu, item, moveAfter) && fallbackToFront) {
                    moveToFront(menu, item)
                }
            }
        }
        return item
    }

    /** 追加无图标菜单项。 */
    fun add(menu: Any?, groupId: Int, itemId: Int, order: Int, title: String): MenuItem? =
            attach(menu, null, itemId, order, title, group = groupId)

    /** 把菜单项挪到首位。 */
    fun moveToFront(menu: Any?, item: Any?) {
        val items = itemsList(menu) ?: return
        val index = indexOfItem(items, item)
        if (index > 0) {
            items.removeAt(index)
            items.add(0, item)
        }
    }

    /** 把菜单项挪到指定标题之后。 */
    fun moveAfterTitle(menu: Any?, item: Any?, anchorTitle: String): Boolean =
            moveRelativeToTitle(menu, item, anchorTitle, true)

    /** 把菜单项挪到指定标题之前。 */
    fun moveBeforeTitle(menu: Any?, item: Any?, anchorTitle: String): Boolean =
            moveRelativeToTitle(menu, item, anchorTitle, false)

    private fun applyIcon(
            item: MenuItem,
            iconRes: Int,
            iconNames: List<String>,
            iconKind: MenuIconKind?
    ) {
        if (iconRes != 0) {
            item.setIcon(iconRes)
            return
        }
        val drawn = iconKind?.let { MenuIcons.create(it) }
                ?: MenuIcons.fallback(iconNames)
        if (drawn != null) item.icon = drawn
    }

    private fun iconResId(view: View?, names: List<String>): Int {
        if (view == null || names.isEmpty()) return 0
        val packageName = view.context.packageName
        for (name in names) {
            for (type in arrayOf("raw", "drawable", "mipmap")) {
                val id = view.resources.getIdentifier(name, type, packageName)
                if (id != 0) return id
            }
        }
        return 0
    }

    private fun findItemById(menu: Any?, itemId: Int): MenuItem? {
        val found = invoke(menu, "findItem", arrayOf(INT_TYPE), arrayOf<Any?>(itemId))
        return found as? MenuItem
    }

    private fun size(menu: Any?): Int =
            (invoke(menu, "size", emptyArray(), emptyArray()) as? Number)?.toInt() ?: 0

    private fun getItem(menu: Any?, index: Int): Any? =
            invoke(menu, "getItem", arrayOf(INT_TYPE), arrayOf<Any?>(index))

    private fun hasMethod(target: Any, name: String): Boolean {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            if (current.declaredMethods.any { it.name == name }) return true
            current = current.superclass
        }
        return false
    }

    private fun invoke(
            target: Any?,
            name: String,
            types: Array<Class<*>>,
            args: Array<Any?>
    ): Any? {
        if (target == null) return null
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            try {
                val method = current.getDeclaredMethod(name, *types)
                method.isAccessible = true
                return method.invoke(target, *args)
            } catch (e: NoSuchMethodException) {
                current = current.superclass
            } catch (t: Throwable) {
                return null
            }
        }
        return null
    }

    private fun itemsList(menu: Any?): MutableList<Any?>? {
        if (menu == null) return null
        var current: Class<*>? = menu.javaClass
        while (current != null && current != Any::class.java) {
            for (candidate in current.declaredFields) {
                if (!List::class.java.isAssignableFrom(candidate.type)) continue
                val value = readField(candidate, menu) ?: continue
                @Suppress("UNCHECKED_CAST")
                if (value is MutableList<*>) return value as MutableList<Any?>
            }
            current = current.superclass
        }
        return null
    }

    private fun readField(field: Field, target: Any): Any? = try {
        field.isAccessible = true
        field.get(target)
    } catch (t: Throwable) {
        null
    }

    private fun moveRelativeToTitle(
            menu: Any?,
            item: Any?,
            anchorTitle: String,
            after: Boolean
    ): Boolean {
        val items = itemsList(menu) ?: return false
        val from = indexOfItem(items, item)
        if (from < 0 || indexOfTitle(items, anchorTitle) < 0) return false
        items.removeAt(from)
        val anchor = indexOfTitle(items, anchorTitle)
        if (anchor < 0) {
            items.add(from, item)
            return false
        }
        items.add(if (after) anchor + 1 else anchor, item)
        return true
    }

    private fun indexOfItem(items: List<Any?>, item: Any?): Int {
        val identity = items.indexOfFirst { it === item }
        if (identity >= 0 || item !is MenuItem) return identity
        val title = item.title?.toString() ?: return -1
        return items.indexOfFirst { candidate ->
            candidate is MenuItem && candidate.title?.toString() == title
        }
    }

    private fun indexOfTitle(items: List<Any?>, title: String): Int =
            items.indexOfFirst { candidate ->
                candidate is MenuItem && candidate.title?.toString() == title
            }
}
