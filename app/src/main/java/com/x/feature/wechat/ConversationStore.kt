package com.x.feature.wechat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 会话分组与自动收录条件。 */
data class ConversationGroup(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val parentId: String = "",
        val conversationIds: Set<String> = emptySet(),
        val labelIds: Set<String> = emptySet(),
        val automatic: ConversationKind = ConversationKind.CUSTOM
)

/** 会话标签页类型。 */
enum class ConversationKind(val title: String) {
    ALL("全部"), UNREAD("未读"), GROUP("群聊"), PRIVATE("私聊"), OFFICIAL("公众号"), CUSTOM("指定会话")
}

/** 首页会话标签页。 */
data class ConversationTab(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val kind: ConversationKind,
        val conversationIds: Set<String> = emptySet()
)

/** 会话分组、标签页与顺序存储。 */
object ConversationStore {
    const val NAMESPACE = "x_conversations"
    private const val GROUPS = "groups"
    private const val TABS = "tabs"
    private const val ACTIVE_ENTRY = "active_entry"

    fun defaults(): List<ConversationTab> = ConversationKind.entries.filter { it != ConversationKind.CUSTOM }
            .map { ConversationTab(it.name.lowercase(), it.title, it) }

    fun groups(context: Context): List<ConversationGroup> = decodeGroups(
            AccountData.preferences(context, NAMESPACE).getString(GROUPS, "[]").orEmpty())

    fun tabs(context: Context): List<ConversationTab> {
        val raw = AccountData.preferences(context, NAMESPACE).getString(TABS, null) ?: return defaults()
        return decodeTabs(raw)
    }

    fun saveGroups(context: Context, values: List<ConversationGroup>) {
        check(AccountData.preferences(context, NAMESPACE).edit().putString(GROUPS, encodeGroups(values)).commit()) {
            "分组保存失败"
        }
        ConversationRuntime.reload(context)
    }

    fun saveTabs(context: Context, values: List<ConversationTab>) {
        check(AccountData.preferences(context, NAMESPACE).edit().putString(TABS, encodeTabs(values)).commit()) {
            "标签页保存失败"
        }
        ConversationRuntime.reload(context)
    }

    fun activeEntry(context: Context): String =
            AccountData.preferences(context, NAMESPACE).getString(ACTIVE_ENTRY, "all").orEmpty()

    fun setActiveEntry(context: Context, id: String) {
        AccountData.preferences(context, NAMESPACE).edit().putString(ACTIVE_ENTRY, id).apply()
        ConversationRuntime.reload(context)
    }

    fun assign(context: Context, talker: String, id: String?) {
        require(talker.isNotBlank())
        val current = groups(context)
        require(id == null || current.any { it.id == id }) { "分组已被删除" }
        saveGroups(context, current.map { group ->
            group.copy(conversationIds = (group.conversationIds - talker).let {
                if (group.id == id) it + talker else it
            })
        })
    }

    fun normalizeGroups(values: List<ConversationGroup>): List<ConversationGroup> {
        val groups = values.map { it.copy(id = it.id.trim(), name = it.name.trim().take(24),
                parentId = it.parentId.trim(), conversationIds = cleanIds(it.conversationIds), labelIds = cleanIds(it.labelIds)) }
                .filter { it.id.isNotEmpty() && it.name.isNotEmpty() }.distinctBy { it.id }.take(100)
        val ids = groups.map { it.id }.toSet()
        val parents = groups.associate { it.id to it.parentId.takeIf { parent -> parent != it.id && parent in ids }.orEmpty() }.toMutableMap()
        groups.forEach { group ->
            val visited = mutableSetOf(group.id)
            var parent = parents[group.id].orEmpty()
            while (parent.isNotEmpty()) {
                if (!visited.add(parent)) { parents[group.id] = ""; break }
                parent = parents[parent].orEmpty()
            }
        }
        val owners = mutableMapOf<String, String>()
        groups.forEach { group -> group.conversationIds.forEach { owners[it] = group.id } }
        return groups.map { group -> group.copy(parentId = parents[group.id].orEmpty(),
                conversationIds = group.conversationIds.filter { owners[it] == group.id }.toSet()) }
    }

    fun normalizeTabs(values: List<ConversationTab>): List<ConversationTab> {
        val tabs = values.filter { it.id.isNotBlank() }.distinctBy { it.id }.take(20).map {
            it.copy(name = it.name.trim().take(24).ifEmpty { it.kind.title }, conversationIds = cleanIds(it.conversationIds))
        }.toMutableList()
        if (tabs.none { it.kind == ConversationKind.ALL }) {
            if (tabs.size == 20) tabs.removeAt(tabs.lastIndex)
            tabs.add(0, defaults().first())
        }
        return tabs
    }

    fun members(groups: List<ConversationGroup>, id: String, labels: List<GroupChatLabel>): Set<String> {
        val selected = linkedSetOf(id)
        var added: Boolean
        do { added = selected.addAll(groups.filter { it.parentId in selected }.map { it.id }) } while (added)
        return groups.filter { it.id in selected }.flatMap { group ->
            group.conversationIds + labels.filter { it.id in group.labelIds }.flatMap { it.groupIds }
        }.toSet()
    }

    fun encodeGroups(values: List<ConversationGroup>): String = JSONArray().apply {
        normalizeGroups(values).forEach { group -> put(JSONObject().put("id", group.id).put("name", group.name)
                .put("parent", group.parentId).put("conversations", JSONArray(group.conversationIds.toList()))
                .put("labels", JSONArray(group.labelIds.toList())).put("automatic", group.automatic.name)) }
    }.toString()

    fun decodeGroups(raw: String): List<ConversationGroup> = runCatching {
        val array = JSONArray(raw)
        normalizeGroups((0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            ConversationGroup(item.optString("id"), item.optString("name"), item.optString("parent"),
                    ids(item.optJSONArray("conversations")), ids(item.optJSONArray("labels")), kind(item.optString("automatic")))
        })
    }.getOrDefault(emptyList())

    fun encodeTabs(values: List<ConversationTab>): String = JSONArray().apply {
        normalizeTabs(values).forEach { tab -> put(JSONObject().put("id", tab.id).put("name", tab.name)
                .put("kind", tab.kind.name).put("conversations", JSONArray(tab.conversationIds.toList()))) }
    }.toString()

    fun decodeTabs(raw: String): List<ConversationTab> = runCatching {
        val array = JSONArray(raw)
        normalizeTabs((0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            ConversationTab(item.optString("id"), item.optString("name"), kind(item.optString("kind")), ids(item.optJSONArray("conversations")))
        })
    }.getOrDefault(defaults())

    internal fun cleanIds(values: Collection<String>): Set<String> = values.map(String::trim).filter(String::isNotEmpty).toSet()
    private fun ids(array: JSONArray?): Set<String> = if (array == null) emptySet() else
            (0 until array.length()).map { array.optString(it) }.let(::cleanIds)
    private fun kind(value: String): ConversationKind = ConversationKind.entries.firstOrNull { it.name == value } ?: ConversationKind.CUSTOM
}
