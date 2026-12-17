package com.x.feature.wechat

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ContextMenu
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.Reflect
import com.x.core.XLog
import com.x.feature.FeatureContext
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Modifier
import java.util.Collections
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

private const val CONVERSATION_TAG = "X/Conversations"

/** 首页会话分组、标签页与筛选。 */
internal object ConversationRuntime {
    private const val GROUP_MENU_ID = 0x58434701
    private const val TAB_MENU_ID = 0x58434702
    private const val FILTER_MENU_ID = 0x58434703
    private val TAB_STRIP_TAG = com.x.R.id.x_conversation_tabs_host
    private val activeRow = ThreadLocal<String?>()
    private val rowTalkers = Collections.synchronizedMap(WeakHashMap<View, String>())
    private val managers = ConcurrentHashMap<String, ConfigSource>()
    private val tabHosts = Collections.synchronizedList(mutableListOf<WeakReference<TabHost>>())
    private val main = Handler(Looper.getMainLooper())

    private data class TabHost(
            val root: ViewGroup,
            val fixedParent: FrameLayout,
            val strip: HorizontalScrollView,
            val content: LinearLayout,
            val actionBarId: Int,
            var actionBar: View? = null,
            var list: View? = null,
            var baseTopMargin: Int? = null,
            var appliedTopMargin: Int? = null,
            var accountKey: String = "",
            var entries: List<Pair<String, String>> = emptyList(),
            var observer: android.view.ViewTreeObserver? = null,
            var listener: android.view.ViewTreeObserver.OnPreDrawListener? = null
    )

    fun install(context: FeatureContext, featureId: String) {
        managers[featureId] = context.config
        context.hooks.onRollback { managers.remove(featureId, context.config) }
        context.hooks.shared("wechat.conversation_home") { hooks -> installShared(context.withHooks(hooks)) }
    }

    fun reload(context: Context? = null) {
        val activity = activityOf(context) ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        main.post {
            if (!activity.isFinishing && !activity.isDestroyed) activity.recreate()
        }
    }

    private fun installShared(context: FeatureContext) {
        runCatching { installTabStrip(context) }.onFailure {
            XLog.w(CONVERSATION_TAG, "首页横向标签栏未安装，保留会话筛选与长按菜单：${XLog.errorType(it)}")
        }
        val query = requireNotNull(context.target("conversation_list_query"))
        val querySignature = query.parameterTypes
        require(querySignature.size == 5 &&
                querySignature[0] == Int::class.javaPrimitiveType &&
                List::class.java.isAssignableFrom(querySignature[1]) &&
                querySignature[2] == String::class.java &&
                querySignature[3] == Boolean::class.javaPrimitiveType &&
                querySignature[4] == String::class.java &&
                Cursor::class.java.isAssignableFrom(query.returnType)) {
            "首页会话查询接口签名不匹配"
        }
        context.hooks.hook(query, XposedInterface.Hooker { chain ->
            val original = chain.proceed()
            val result = original as? Cursor ?: return@Hooker original
            if (activeRow.get() != null) return@Hooker result
            val app = context.appContext ?: return@Hooker result
            val filter = runCatching { activeFilter(app) }.getOrNull() ?: return@Hooker result
            filterCursor(result, filter)
        }, "x.conversation.query")

        val longClick = requireNotNull(context.target("conversation_item_long_click"))
        val longTypes = longClick.parameterTypes
        require(longClick.returnType == Boolean::class.javaPrimitiveType && longTypes.size == 4 &&
                AdapterView::class.java.isAssignableFrom(longTypes[0]) && View::class.java.isAssignableFrom(longTypes[1]) &&
                longTypes[2] == Int::class.javaPrimitiveType && longTypes[3] == Long::class.javaPrimitiveType) {
            "首页会话长按接口签名不匹配"
        }
        context.hooks.hook(longClick, XposedInterface.Hooker { chain ->
            val args = chain.getArgs()
            val adapter = args.getOrNull(0) as? AdapterView<*>
            val row = args.getOrNull(1) as? View
            val position = Reflect.intOf(args.getOrNull(2)) ?: -1
            val talker = adapter?.getItemAtPosition(position)?.let(::talkerOf) ?: row?.let(::talkerOf)
            if (row != null && talker != null) rowTalkers[row] = talker
            val previous = activeRow.get()
            activeRow.set(talker)
            try {
                chain.proceed()
            } finally {
                if (previous == null) activeRow.remove() else activeRow.set(previous)
            }
        }, "x.conversation.long_click")

        val contextMenuHook = XposedInterface.Hooker { chain ->
            val result = chain.proceed()
            val menu = chain.getArgs().firstOrNull() as? ContextMenu
            val args = chain.getArgs()
            val view = (args.getOrNull(1) as? View) ?: (chain.getThisObject() as? View)
            val talker = view?.let { rowTalkers[it] } ?: activeRow.get()
            if (menu != null && view != null && talker != null) attachMenu(menu, view, talker)
            result
        }
        val createMenu = View::class.java.getDeclaredMethod("createContextMenu", ContextMenu::class.java)
        context.hooks.hook(createMenu, contextMenuHook, "x.conversation.context_menu.view")
        context.targetList("conversation_context_menu_create").distinct().forEachIndexed { index, method ->
            context.hooks.optionalHook(method, contextMenuHook, "x.conversation.context_menu.host.$index")
        }
        XLog.i(CONVERSATION_TAG, "首页会话分组与标签页已安装")
    }

    private fun installTabStrip(context: FeatureContext) {
        val ownerClass = requireNotNull(Reflect.classOf(MAIN_UI_CLASS, context.loader)) {
            "首页 MainUI 类未加载"
        }
        val rootField = ownerClass.declaredFields.filter {
            !Modifier.isStatic(it.modifiers) && it.type.name == MAIN_VIEW_CLASS
        }.singleOrNull()?.apply { isAccessible = true } ?: error("首页 MainUI 的唯一根视图字段未解析")
        val layout = Reflect.methodByCount(ownerClass, "getLayoutView", 0)
                ?.takeIf { View::class.java.isAssignableFrom(it.returnType) && !Modifier.isStatic(it.modifiers) }
                ?: error("首页 MainUI.getLayoutView 未解析")
        val resume = Reflect.methodByCount(ownerClass, "onResume", 0)
                ?.takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
                ?: error("首页 MainUI.onResume 未解析")
        val destroy = Reflect.methodByCount(ownerClass, "onDestroy", 0)
                ?.takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
                ?: error("首页 MainUI.onDestroy 未解析")

        context.hooks.hook(layout, XposedInterface.Hooker { chain ->
            val result = chain.proceed()
            (result as? ViewGroup)?.let { root -> main.post { ensureTabHost(root) } }
            result
        }, "x.conversation.tabs.layout")
        context.hooks.hook(resume, XposedInterface.Hooker { chain ->
            val result = chain.proceed()
            (Reflect.read(chain.getThisObject(), rootField) as? ViewGroup)
                    ?.let { root -> main.post { ensureTabHost(root) } }
            result
        }, "x.conversation.tabs.resume")
        context.hooks.hook(destroy, XposedInterface.Hooker { chain ->
            val root = Reflect.read(chain.getThisObject(), rootField) as? ViewGroup
            val result = chain.proceed()
            root?.let(::removeTabHost)
            result
        }, "x.conversation.tabs.destroy")
        context.hooks.onRollback { main.post { clearTabHosts() } }
    }

    private fun ensureTabHost(root: ViewGroup) {
        val existing = root.getTag(TAB_STRIP_TAG) as? TabHost
        val hostPackage = root.context.packageName
        val contentId = root.resources.getIdentifier("jlt", "id", hostPackage)
        val fixedParent = generateSequence(root.parent) { (it as? View)?.parent }
                .filterIsInstance<FrameLayout>()
                .firstOrNull { it.id == contentId } ?: return
        val actionBarId = root.resources.getIdentifier("ei", "id", hostPackage)
        if (contentId == 0 || actionBarId == 0) return
        if (existing != null && existing.strip.parent === fixedParent) {
            updateTabHost(existing)
            return
        }
        if (existing != null) removeTabHost(root)
        val strip = HorizontalScrollView(root.context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            visibility = View.INVISIBLE
            tag = "x:conversation-tabs"
        }
        val content = LinearLayout(root.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        strip.addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val height = dp(root, 48)
        fixedParent.addView(strip, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.TOP))
        strip.bringToFront()
        val host = TabHost(root, fixedParent, strip, content, actionBarId)
        root.setTag(TAB_STRIP_TAG, host)
        val observer = root.viewTreeObserver
        val listener = android.view.ViewTreeObserver.OnPreDrawListener {
            runCatching { updateTabHost(host) }.onFailure {
                XLog.w(CONVERSATION_TAG, "更新首页标签栏失败：${XLog.errorType(it)}")
            }
            true
        }
        host.observer = observer
        host.listener = listener
        observer.addOnPreDrawListener(listener)
        rememberTabHost(host)
        updateTabHost(host)
    }

    private fun updateTabHost(host: TabHost) {
        val context = host.root.context
        val account = AccountData.key(context)
        if (account.isBlank()) {
            host.strip.visibility = View.GONE
            restoreListMargin(host)
            return
        }
        if (host.accountKey != account) {
            host.accountKey = account
            host.entries = emptyList()
        }
        val entries = buildList {
            val tabsEnabled = enabled(XConfig.KEY_CONVERSATION_TABS, XConfig.DEFAULT_CONVERSATION_TABS)
            val groupsEnabled = enabled(XConfig.KEY_CONVERSATION_GROUPS, XConfig.DEFAULT_CONVERSATION_GROUPS)
            if (!tabsEnabled && !groupsEnabled) return@buildList
            add("all" to "全部")
            if (tabsEnabled) ConversationStore.tabs(context).filter { it.kind != ConversationKind.ALL }
                    .forEach { add(it.id to it.name) }
            if (groupsEnabled) ConversationStore.groups(context)
                    .forEach { add("group:${it.id}" to "分组：${it.name}") }
        }.distinctBy { it.first }
        if (entries != host.entries) {
            host.entries = entries
            renderTabButtons(host)
        }
        if (entries.isEmpty()) {
            host.strip.visibility = View.GONE
            restoreListMargin(host)
            return
        }

        val list = findConversationList(host.root)
        if (host.list !== list) {
            restoreListMargin(host)
            host.list = list
            host.baseTopMargin = null
            host.appliedTopMargin = null
        }
        val actionBar = host.actionBar?.takeIf { it.isAttachedToWindow && it.rootView === host.root.rootView }
                ?: host.root.rootView.findViewById<View>(host.actionBarId).also { host.actionBar = it }
        val layout = list?.layoutParams as? RelativeLayout.LayoutParams
        if (list == null || list.parent !== host.root || actionBar == null || !actionBar.isShown || layout == null) {
            host.strip.visibility = View.INVISIBLE
            if (layout == null || list.parent !== host.root) restoreListMargin(host)
            return
        }

        val currentMargin = layout.topMargin
        if (host.appliedTopMargin != currentMargin) host.baseTopMargin = currentMargin
        val base = host.baseTopMargin ?: currentMargin
        val stripHeight = host.strip.layoutParams.height.takeIf { it > 0 } ?: dp(host.root, 48)
        val desiredMargin = base + stripHeight
        if (layout.topMargin != desiredMargin) {
            layout.topMargin = desiredMargin
            host.appliedTopMargin = desiredMargin
            list.layoutParams = layout
            host.strip.visibility = View.INVISIBLE
            return
        }
        host.appliedTopMargin = desiredMargin

        val titleLocation = IntArray(2)
        val parentLocation = IntArray(2)
        actionBar.getLocationInWindow(titleLocation)
        host.fixedParent.getLocationInWindow(parentLocation)
        val top = titleLocation[1] + actionBar.height - parentLocation[1] + host.fixedParent.scrollY
        host.strip.y = top.toFloat()
        host.strip.visibility = if (top >= 0 && top + stripHeight <= host.fixedParent.height) View.VISIBLE else View.INVISIBLE
    }

    private fun renderTabButtons(host: TabHost) {
        host.content.removeAllViews()
        val selected = ConversationStore.activeEntry(host.root.context)
        val dark = host.root.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val density = host.root.resources.displayMetrics.density
        host.entries.forEach { (id, title) ->
            val active = id == selected
            val button = TextView(host.root.context).apply {
                text = title
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else if (dark) Color.LTGRAY else Color.DKGRAY)
                background = GradientDrawable().apply {
                    cornerRadius = 18f * density
                    setColor(if (active) Color.rgb(7, 193, 96) else if (dark) Color.rgb(48, 48, 48) else Color.WHITE)
                }
                setPadding(dp(host.root, 14), dp(host.root, 7), dp(host.root, 14), dp(host.root, 7))
                setOnClickListener {
                    ConversationStore.setActiveEntry(host.root.context, id)
                    renderTabButtons(host)
                }
            }
            val params = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.marginStart = dp(host.root, 6)
            params.marginEnd = dp(host.root, 6)
            host.content.addView(button, params)
        }
    }

    private fun findConversationList(root: ViewGroup): View? {
        for (index in 0 until root.childCount) {
            val child = root.getChildAt(index)
            if (child.javaClass.name in setOf(
                            "com.tencent.mm.ui.conversation.ConversationListView",
                            "com.tencent.mm.ui.conversation.recycler.ConversationRecyclerView")) {
                return child.takeIf { it.visibility != View.GONE }
            }
        }
        return null
    }

    private fun restoreListMargin(host: TabHost) {
        val list = host.list ?: return
        val params = list.layoutParams as? RelativeLayout.LayoutParams ?: return
        val base = host.baseTopMargin ?: return
        if (params.topMargin == host.appliedTopMargin) {
            params.topMargin = base
            list.layoutParams = params
        }
        host.baseTopMargin = null
        host.appliedTopMargin = null
    }

    private fun rememberTabHost(host: TabHost) = synchronized(tabHosts) {
        tabHosts.removeAll { it.get() == null || it.get() === host }
        tabHosts.add(WeakReference(host))
    }

    private fun removeTabHost(root: ViewGroup) {
        val host = root.getTag(TAB_STRIP_TAG) as? TabHost ?: return
        host.observer?.takeIf { it.isAlive }?.let { observer ->
            host.listener?.let(observer::removeOnPreDrawListener)
        }
        restoreListMargin(host)
        (host.strip.parent as? ViewGroup)?.removeView(host.strip)
        root.setTag(TAB_STRIP_TAG, null)
        synchronized(tabHosts) { tabHosts.removeAll { it.get() == null || it.get() === host } }
    }

    private fun clearTabHosts() {
        val roots = synchronized(tabHosts) {
            tabHosts.mapNotNull { it.get()?.root }.also { tabHosts.clear() }
        }
        roots.forEach(::removeTabHost)
    }

    private fun dp(view: View, value: Int): Int =
            (view.resources.displayMetrics.density * value + 0.5f).toInt()

    private const val MAIN_UI_CLASS = "com.tencent.mm.ui.conversation.MainUI"
    private const val MAIN_VIEW_CLASS = "com.tencent.mm.ui.conversation.MainUIView"

    private fun attachMenu(menu: ContextMenu, view: View, talker: String) {
        val activity = UiSupport.activityOf(view) ?: return
        if (enabled(XConfig.KEY_CONVERSATION_GROUPS, XConfig.DEFAULT_CONVERSATION_GROUPS) &&
                ConversationFilter.isGroup(talker)) {
            addMenuItem(menu, activity, talker, GROUP_MENU_ID, "设置会话分组") {
                editGroupMembership(activity, talker)
            }
        }
        if (enabled(XConfig.KEY_CONVERSATION_TABS, XConfig.DEFAULT_CONVERSATION_TABS)) {
            addMenuItem(menu, activity, talker, TAB_MENU_ID, "加入会话标签页") {
                editTabMembership(activity, talker)
            }
        }
        if (enabled(XConfig.KEY_CONVERSATION_GROUPS, XConfig.DEFAULT_CONVERSATION_GROUPS) ||
                enabled(XConfig.KEY_CONVERSATION_TABS, XConfig.DEFAULT_CONVERSATION_TABS)) {
            addMenuItem(menu, activity, talker, FILTER_MENU_ID, "选择首页筛选") {
                selectFilter(activity)
            }
        }
    }

    private fun addMenuItem(
            menu: ContextMenu,
            activity: Activity,
            talker: String,
            id: Int,
            title: String,
            action: () -> Unit
    ) {
        menu.removeItem(id)
        menu.add(0, id, 0, title).setOnMenuItemClickListener {
            if (!activity.isFinishing && !activity.isDestroyed) action()
            true
        }
    }

    private fun enabled(key: String, default: Boolean): Boolean = managers.values.any { config ->
        FeatureSwitch.on(config, key, default)
    }

    private fun activeFilter(context: Context): ConversationFilter? {
        val tabsEnabled = enabled(XConfig.KEY_CONVERSATION_TABS, XConfig.DEFAULT_CONVERSATION_TABS)
        val groupsEnabled = enabled(XConfig.KEY_CONVERSATION_GROUPS, XConfig.DEFAULT_CONVERSATION_GROUPS)
        if (!tabsEnabled && !groupsEnabled) return null
        val active = ConversationStore.activeEntry(context)
        val groups = if (groupsEnabled) ConversationStore.groups(context) else emptyList()
        val labels = if (groupsEnabled) GroupChatLabelStore.load(context) else emptyList()
        if (groupsEnabled && active.startsWith("group:")) {
            val id = active.removePrefix("group:")
            val group = groups.firstOrNull { it.id == id } ?: return null
            val members = ConversationStore.members(groups, id, labels)
            val kinds = group.automatic.takeUnless { it == ConversationKind.CUSTOM }?.let(::setOf).orEmpty()
            return ConversationFilter(kinds, members)
        }
        if (!tabsEnabled) return null
        val tabs = ConversationStore.tabs(context)
        val tab = tabs.firstOrNull { it.id == active }
                ?: tabs.firstOrNull { it.kind == ConversationKind.ALL }
                ?: return null
        if (tab.kind == ConversationKind.ALL) return null
        if (tab.kind == ConversationKind.CUSTOM) return ConversationFilter(emptySet(), tab.conversationIds)
        return ConversationFilter(setOf(tab.kind))
    }

    private fun filterCursor(cursor: Cursor, filter: ConversationFilter): Cursor {
        val usernameColumn = sequenceOf("username", "rconversation.username", "talker")
                .map(cursor::getColumnIndex).firstOrNull { it >= 0 } ?: return cursor
        val unreadColumn = cursor.getColumnIndex("unReadCount")
        val mutedColumn = cursor.getColumnIndex("unReadMuteCount")
        val officialColumn = cursor.getColumnIndex("verifyFlag")
        val columns = cursor.columnNames ?: return cursor
        val matrix = MatrixCursor(columns)
        val originalPosition = cursor.position
        try {
            if (cursor.moveToFirst()) do {
                val username = cursor.getString(usernameColumn).orEmpty()
                val unread = unreadColumn.takeIf { it >= 0 }?.let(cursor::getInt) ?: 0
                val muted = mutedColumn.takeIf { it >= 0 }?.let(cursor::getInt) ?: 0
                val official = officialColumn.takeIf { it >= 0 }?.let(cursor::getInt)?.let { it != 0 }
                        ?: username.startsWith("gh_")
                if (filter.accepts(username, unread, muted, official)) {
                    matrix.addRow(Array(columns.size) { index ->
                        when (cursor.getType(index)) {
                            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                            Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(index)
                            Cursor.FIELD_TYPE_NULL -> null
                            else -> cursor.getString(index)
                        }
                    })
                }
            } while (cursor.moveToNext())
            cursor.close()
            return matrix
        } catch (error: Throwable) {
            runCatching { cursor.moveToPosition(originalPosition) }
            matrix.close()
            XLog.w(CONVERSATION_TAG, "筛选首页会话失败：${XLog.errorType(error)}")
            return cursor
        }
    }

    private fun talkerOf(value: Any?): String? {
        if (value == null) return null
        if (value is String) return value.takeIf(::looksLikeTalker)
        val names = arrayOf("field_username", "username", "talker", "field_talker", "getUsername", "getTalker")
        names.forEach { name ->
            val member = if (name.startsWith("get")) {
                Reflect.invoke(value, Reflect.methodByCount(value.javaClass, name, 0))
            } else {
                Reflect.read(value, Reflect.field(value.javaClass, name))
            }
            (member as? String)?.trim()?.takeIf(::looksLikeTalker)?.let { return it }
        }
        Reflect.allFields(value.javaClass).asSequence()
                .filter { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
                .mapNotNull { Reflect.read(value, it) as? String }
                .map(String::trim)
                .firstOrNull(::looksLikeTalker)?.let { return it }
        return null
    }

    private fun looksLikeTalker(value: String): Boolean {
        val id = value.trim()
        return id.endsWith("@chatroom") || id.endsWith("@im.chatroom") || id.startsWith("wxid_") ||
                id.startsWith("gh_") || id.matches(Regex("[A-Za-z0-9_@.\\-]{4,128}"))
    }

    private fun editGroupMembership(activity: Activity, talker: String) {
        val groups = ConversationStore.groups(activity)
        if (groups.isEmpty()) {
            editGroupName(activity, talker)
            return
        }
        val selected = groups.indexOfFirst { talker in it.conversationIds }
        val choices = groups.map { it.name }.toTypedArray() + "移出所有分组" + "新建分组"
        AlertDialog.Builder(activity).setTitle("设置会话分组")
                .setSingleChoiceItems(choices, selected) { dialog, which ->
                    dialog.dismiss()
                    when {
                        which < groups.size -> ConversationStore.assign(activity, talker, groups[which].id)
                        which == groups.size -> ConversationStore.assign(activity, talker, null)
                        else -> editGroupName(activity, talker)
                    }
                }.setNegativeButton("取消", null).show()
    }

    private fun editGroupName(activity: Activity, talker: String) {
        val input = EditText(activity).apply { hint = "分组名称" }
        AlertDialog.Builder(activity).setTitle("新建会话分组").setView(input)
                .setNegativeButton("取消", null).setPositiveButton("创建并加入") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isEmpty()) {
                        Toast.makeText(activity, "分组名称不能为空", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    ConversationStore.saveGroups(activity, ConversationStore.groups(activity) +
                            ConversationGroup(name = name, conversationIds = setOf(talker)))
                }.show()
    }

    private fun editTabMembership(activity: Activity, talker: String) {
        val tabs = ConversationStore.tabs(activity).filter { it.kind == ConversationKind.CUSTOM }
        if (tabs.isEmpty()) {
            val input = EditText(activity).apply { hint = "标签页名称" }
            AlertDialog.Builder(activity).setTitle("新建会话标签页").setView(input)
                    .setNegativeButton("取消", null).setPositiveButton("创建并加入") { _, _ ->
                        val name = input.text.toString().trim()
                        if (name.isEmpty()) {
                            Toast.makeText(activity, "标签页名称不能为空", Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        val tab = ConversationTab(name = name, kind = ConversationKind.CUSTOM,
                                conversationIds = setOf(talker))
                        ConversationStore.saveTabs(activity, ConversationStore.tabs(activity) + tab)
                    }.show()
            return
        }
        val selected = tabs.map { talker in it.conversationIds }.toBooleanArray()
        AlertDialog.Builder(activity).setTitle("加入会话标签页")
                .setMultiChoiceItems(tabs.map { it.name }.toTypedArray(), selected) { _, which, checked ->
                    selected[which] = checked
                }.setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
                    val selectedIds = tabs.indices.filter { selected[it] }.map { tabs[it].id }.toSet()
                    ConversationStore.saveTabs(activity, ConversationStore.tabs(activity).map { tab ->
                        if (tab.kind != ConversationKind.CUSTOM) tab else if (tab.id in selectedIds) {
                            tab.copy(conversationIds = tab.conversationIds + talker)
                        } else {
                            tab.copy(conversationIds = tab.conversationIds - talker)
                        }
                    })
                }.show()
    }

    private fun selectFilter(activity: Activity) {
        val tabsEnabled = enabled(XConfig.KEY_CONVERSATION_TABS, XConfig.DEFAULT_CONVERSATION_TABS)
        val groupsEnabled = enabled(XConfig.KEY_CONVERSATION_GROUPS, XConfig.DEFAULT_CONVERSATION_GROUPS)
        val tabs = if (tabsEnabled) ConversationStore.tabs(activity) else emptyList()
        val groups = if (groupsEnabled) ConversationStore.groups(activity) else emptyList()
        val entries = tabs.map { it.id to it.name } + groups.map { "group:${it.id}" to "分组：${it.name}" }
        if (entries.isEmpty()) return
        val active = ConversationStore.activeEntry(activity)
        val selected = entries.indexOfFirst { it.first == active }
        AlertDialog.Builder(activity).setTitle("选择首页筛选")
                .setSingleChoiceItems(entries.map { it.second }.toTypedArray(), selected) { dialog, which ->
                    dialog.dismiss()
                    entries.getOrNull(which)?.first?.let { ConversationStore.setActiveEntry(activity, it) }
                }.setNegativeButton("取消", null).show()
    }

    private fun activityOf(context: Context?): Activity? {
        var current = context
        repeat(24) {
            when (current) {
                is Activity -> return current
                is ContextWrapper -> current = current.baseContext
                else -> return null
            }
        }
        return null
    }
}

/** 首页会话分组。 */
class ConversationGroupsFeature : com.x.feature.Feature {
    override val spec = com.x.feature.FeatureRegistry.find("conversation_groups")!!
    override fun install(context: FeatureContext) = ConversationRuntime.install(context, spec.id)
}

/** 首页会话标签页。 */
class ConversationTabsFeature : com.x.feature.Feature {
    override val spec = com.x.feature.FeatureRegistry.find("conversation_tabs")!!
    override fun install(context: FeatureContext) = ConversationRuntime.install(context, spec.id)
}
