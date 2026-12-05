package com.x.feature.wechat

import android.app.Activity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ListView
import com.x.core.Reflect
import com.x.feature.FeatureContext
import java.io.InputStream
import java.lang.reflect.Field
import java.lang.reflect.Method

private const val FAV_INDEX_CLASS = "com.tencent.mm.plugin.fav.ui.FavoriteIndexUI"
private const val FAV_SELECT_CLASS = "com.tencent.mm.plugin.fav.ui.FavSelectUI"

/** 收藏域的反射目标与取项规则。 */
class FavoriteTargets(
        /** 收藏长按菜单构造器。 */
        val menuCreate: Method?,
        /** 收藏主页菜单点击。 */
        val menuClick: Method?,
        /** 收藏主页选人页返回。 */
        val activityResult: Method?,
        /** 聊天「+ → 收藏」选择页点击。 */
        val selectClick: Method?,
        /** 收藏 data 的真实 VFS 路径。 */
        val dataPath: Method?,
        /** 收藏项下载入口。 */
        val download: Method?,
        /** VFS 路径 → InputStream。 */
        val vfsOpen: Method?,
        /** 选人页属性初始化。 */
        val listAttrInit: Method?,
        /** 选人页属性基值。 */
        val listAttrBase: Field?,
        /** 选人页属性计算。 */
        val listAttrBuild: Method?,
        /** 微信菜单带图标的加项入口。 */
        val menuIconAdd: Method?
) {
    companion object {

        /** 该版本一个入口都没定位到时的空集合。 */
        val EMPTY = FavoriteTargets(
                null, null, null, null, null, null, null, null, null, null, null)

        /** 从功能上下文解析收藏域目标。 */
        fun from(context: FeatureContext): FavoriteTargets {
            val menuCreate = context.targetList("fav_menu_create")
                    .firstOrNull { it.parameterTypes.size == 3 }
            val menuClick = context.targetList("fav_menu_click")
                    .firstOrNull { it.parameterTypes.size == 4 }
            val activityResult = resolve(
                    context, "fav_activity_result", FAV_INDEX_CLASS, "onActivityResult", 3)
            val selectClick = resolve(context, "fav_select_click", FAV_SELECT_CLASS, "onItemClick", 4)
            val dataPath = context.targetList("fav_data_path").singleOrNull()?.takeIf {
                it.parameterCount == 1 && it.returnType == String::class.java
            }
            val download = context.targetList("fav_download")
                    .firstOrNull { it.parameterTypes.size == 2 }
            val vfsOpen = context.targetList("fav_vfs_open").singleOrNull()?.takeIf {
                it.parameterTypes.contentEquals(arrayOf(String::class.java)) && it.returnType == InputStream::class.java
            }
            val listAttrInit = context.targetList("fav_list_attr_init")
                    .firstOrNull { it.parameterTypes.isEmpty() }
            val listAttrBase = listAttrInit?.declaringClass?.let { Reflect.field(it, "c") }
            val listAttrBuild = context.targetList("fav_list_attr_build")
                    .firstOrNull {
                        it.parameterTypes.size == 1 &&
                                it.parameterTypes[0] == IntArray::class.java &&
                                it.returnType == Int::class.javaPrimitiveType
                    }
            val menuIconAdd = context.targetList("fav_menu_icon_add").singleOrNull()?.takeIf {
                val types = it.parameterTypes
                types.size == 5 &&
                        types[0] == Int::class.javaPrimitiveType &&
                        types[1] == Int::class.javaPrimitiveType &&
                        types[2] == Int::class.javaPrimitiveType &&
                        CharSequence::class.java.isAssignableFrom(types[3]) &&
                        types[4] == Int::class.javaPrimitiveType &&
                        MenuItem::class.java.isAssignableFrom(it.returnType)
            }
            if (menuCreate == null && menuClick == null && activityResult == null &&
                    selectClick == null && dataPath == null && download == null &&
                    vfsOpen == null && listAttrInit == null && listAttrBase == null &&
                    listAttrBuild == null && menuIconAdd == null) {
                return EMPTY
            }
            return FavoriteTargets(
                    menuCreate, menuClick, activityResult, selectClick, dataPath, download,
                    vfsOpen, listAttrInit, listAttrBase, listAttrBuild, menuIconAdd)
        }

        /** 按锚点取方法；锚点未命中时在明文类上按覆写方法名查找。 */
        private fun resolve(
                context: FeatureContext,
                id: String,
                className: String,
                name: String,
                paramCount: Int,
                validator: (Method) -> Boolean = { true }
        ): Method? {
            val anchored = context.targetList(id).firstOrNull { validator(it) }
            if (anchored != null) return anchored
            val clazz = Reflect.classOf(className, context.loader) ?: return null
            return Reflect.matchingMethods(clazz) { candidate ->
                candidate.name == name &&
                        candidate.parameterTypes.size == paramCount && validator(candidate)
            }.firstOrNull()
        }

        /** 列表 adapter 给的收藏项有三层口径：包装层本身、包装层里的真实项、去掉 UI 状态的浅拷贝。 */
        fun candidates(favorite: Any?): List<Any> {
            if (favorite == null) return emptyList()
            val result = ArrayList<Any>(3)
            result.add(favorite)
            val nested = field(favorite, "T1")
            if (nested != null && nested !== favorite) result.add(nested)
            val copy = try {
                findMethod(favorite.javaClass, "r0", 0)?.invoke(favorite)
            } catch (_: Throwable) {
                null
            }
            if (copy != null && copy !== favorite && result.none { it === copy }) result.add(copy)
            return result
        }

        /** 收藏项的真实类型，取第一个非 0 的 field_type，用于判断收藏类型与诊断。 */
        fun favoriteType(favorite: Any?): Int =
                candidates(favorite).map { intField(it, "field_type") }.firstOrNull { it != 0 } ?: 0

        /** 收藏项是不是语音。 */
        fun isVoice(favorite: Any?): Boolean = voice(favorite) != null

        /** 取真正的语音收藏项，包装层的 field_type 不一定是收藏类型。 */
        fun voice(favorite: Any?): Any? =
                candidates(favorite).firstOrNull { intField(it, "field_type") == 3 }

        /** 取收藏项协议体。 */
        fun favoriteProto(favorite: Any?): Any? {
            for (item in candidates(favorite)) {
                val proto = field(item, "field_favProto")
                if (proto != null) return proto
            }
            return null
        }

        /** 取协议体里的第一个数据项。 */
        fun firstData(proto: Any?): Any? {
            val list = field(proto, "f")
            if (list is List<*>) {
                for (item in list) {
                    if (item != null) return item
                }
            }
            return null
        }

        /** 取数据项里的语音时长。 */
        fun dataDuration(data: Any?): Int = intField(data, "y")

        /** 取收藏 data 的候选路径，按可信度排序。 */
        fun dataPaths(pathMethod: Method?, data: Any?): List<String> {
            if (data == null) return emptyList()
            val values = LinkedHashSet<String>()
            if (pathMethod != null) {
                try {
                    val value = pathMethod.invoke(null, data)
                    if (value is String && value.isNotEmpty()) values.add(value)
                } catch (_: Throwable) {
                }
            }
            for (name in arrayOf("d", "f")) {
                val value = field(data, name)
                if (value is String && value.isNotEmpty()) values.add(value)
            }
            for (value in pathFields(data)) values.add(value)
            return values.toList()
        }

        /** 读数据项里所有像路径的字符串字段。 */
        private fun pathFields(target: Any): List<String> {
            val values = ArrayList<String>()
            var current: Class<*>? = target.javaClass
            while (current != null && current != Any::class.java) {
                for (candidate in current.declaredFields) {
                    if (candidate.type != String::class.java) continue
                    val value = try {
                        candidate.isAccessible = true
                        candidate.get(target) as? String
                    } catch (_: Throwable) {
                        null
                    }
                    if (!value.isNullOrEmpty() && value.contains('/')) values.add(value)
                }
                current = current.superclass
            }
            return values
        }

        /** 取长按菜单构造器里记的列表 UI。 */
        fun menuUi(builder: Any?): Any? = field(builder, "c")

        /** 长按菜单记下的列表 position（含 header）。 */
        fun menuPosition(builder: Any?): Int = intField(builder, "a")

        /** 按原生 Z.i(position - header) 反查收藏项。 */
        fun menuItem(builder: Any?): Any? {
            val ui = menuUi(builder)
            return adapterItem(adapterOf(ui), intField(builder, "a") - headerViews(ui))
        }

        /** 按 f8 的列表 position 取收藏项。 */
        fun activityItem(activity: Activity?, position: Int): Any? {
            if (activity == null || position < 0) return null
            return try {
                adapterItem(adapterOf(activity), position - headerViews(activity))
            } catch (_: Throwable) {
                null
            }
        }

        /** 取 FavSelectUI.onItemClick 对应的收藏项。 */
        fun selectItem(args: List<Any?>): Any? {
            if (args.size > 1 && args[1] is View) {
                val holder = (args[1] as View).tag
                val item = field(holder, "a")
                if (item != null) return item
            }
            if (args.size > 2 && args[0] is AdapterView<*>) {
                val position = (args[2] as? Number)?.toInt() ?: return null
                return (args[0] as AdapterView<*>).getItemAtPosition(position)
            }
            return null
        }

        /** 取选择页当前会话。 */
        fun selectTalker(activity: Activity?): String? {
            val value = field(activity, "Z")
            if (value is String && value.trim().isNotEmpty()) return value.trim()
            if (activity != null && activity.intent != null) {
                val extra = activity.intent.getStringExtra("key_to_user")
                if (extra != null && extra.trim().isNotEmpty()) return extra.trim()
            }
            return null
        }

        /** 加菜单项。 */
        fun addMenuItem(
                iconAdd: Method?,
                menu: Any?,
                group: Int,
                id: Int,
                order: Int,
                title: CharSequence?,
                icon: Int
        ): MenuItem? {
            if (iconAdd != null) {
                try {
                    val added = iconAdd.invoke(menu, group, id, order, title, icon)
                    if (added is MenuItem) {
                        added.setIcon(icon)
                        return added
                    }
                } catch (_: Throwable) {
                }
            }
            if (menu is Menu) {
                return try {
                    val item = menu.add(group, id, order, title)
                    item.setIcon(icon)
                    item
                } catch (_: Throwable) {
                    null
                }
            }
            return null
        }

        /** 计算选人页 list_attr 属性值。 */
        fun listAttrValue(init: Method?, base: Field?, build: Method?): Int {
            if (init == null || base == null || build == null) return 0
            return try {
                init.invoke(null)
                (build.invoke(null, intArrayOf(base.getInt(null), 0x400) as Any) as? Int) ?: 0
            } catch (_: Throwable) {
                0
            }
        }

        /** 取列表 adapter。 */
        private fun adapterOf(owner: Any?): Any? = field(owner, "Z")

        /** 取列表 header 数量。 */
        private fun headerViews(owner: Any?): Int {
            if (owner is ListView) return owner.headerViewsCount
            val list = field(owner, "h")
            return (list as? ListView)?.headerViewsCount ?: 0
        }

        /** 按 adapter 取项。 */
        private fun adapterItem(adapter: Any?, position: Int): Any? {
            if (adapter == null || position < 0) return null
            val getItem = findMethod(adapter.javaClass, "getItem", 1)
            if (getItem != null) {
                try {
                    return getItem.invoke(adapter, position)
                } catch (_: Throwable) {
                }
            }
            val i = findMethod(adapter.javaClass, "i", 1) ?: return null
            return try {
                i.invoke(adapter, position)
            } catch (_: Throwable) {
                null
            }
        }

        /** 按名字与参数个数找方法。 */
        private fun findMethod(type: Class<*>?, name: String, parameterCount: Int): Method? {
            if (type == null) return null
            for (method in type.declaredMethods) {
                if (method.name == name && method.parameterTypes.size == parameterCount) {
                    method.isAccessible = true
                    return method
                }
            }
            for (method in type.methods) {
                if (method.name == name && method.parameterTypes.size == parameterCount) {
                    method.isAccessible = true
                    return method
                }
            }
            return null
        }

        /** 按名字读字段。 */
        private fun field(target: Any?, name: String): Any? {
            if (target == null) return null
            val found = findField(target.javaClass, name) ?: return null
            return try {
                found.get(target)
            } catch (_: Throwable) {
                null
            }
        }

        /** 按名字读整数字段。 */
        private fun intField(target: Any?, name: String): Int =
                (field(target, name) as? Number)?.toInt() ?: 0

        /** 沿父类链按名字找字段。 */
        private fun findField(type: Class<*>?, name: String): Field? {
            var current = type
            while (current != null) {
                try {
                    return current.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: NoSuchFieldException) {
                    current = current.superclass
                }
            }
            return null
        }
    }
}
