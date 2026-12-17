package com.x.feature.wechat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 群聊标签。 */
data class GroupChatLabel(
    val id: String,
    val name: String,
    val groupIds: Set<String>
)

/** 群聊标签存储。 */
object GroupChatLabelStore {

    const val NAMESPACE = "x_group_chat_labels"
    private const val KEY_LABELS = "labels"

    fun load(context: Context): List<GroupChatLabel> {
        val prefs = runCatching { AccountData.preferences(context, NAMESPACE) }.getOrNull() ?: return emptyList()
        val raw = prefs.getString(KEY_LABELS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val labels = ArrayList<GroupChatLabel>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").trim()
                val name = item.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val groups = linkedSetOf<String>()
                val groupArray = item.optJSONArray("groups") ?: JSONArray()
                for (groupIndex in 0 until groupArray.length()) {
                    groupArray.optString(groupIndex).trim()
                        .takeIf(String::isNotEmpty)
                        ?.let(groups::add)
                }
                labels.add(GroupChatLabel(id, name, groups))
            }
            labels
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, labels: List<GroupChatLabel>): Boolean {
        val prefs = runCatching { AccountData.preferences(context, NAMESPACE) }.getOrNull() ?: return false
        val array = JSONArray()
        val ids = HashSet<String>()
        val names = HashSet<String>()
        labels.forEach { label ->
            val name = label.name.trim().take(24)
            if (name.isEmpty()) return@forEach
            val id = label.id.trim().ifEmpty { UUID.randomUUID().toString() }
            if (!ids.add(id) || !names.add(name.lowercase())) return@forEach
            val groups = JSONArray()
            label.groupIds.map { it.trim() }
                .filter(String::isNotEmpty)
                .distinct()
                .forEach { groups.put(it) }
            array.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("groups", groups)
            )
        }
        return prefs.edit().putString(KEY_LABELS, array.toString()).commit()
    }

    fun newLabel(): GroupChatLabel =
        GroupChatLabel(UUID.randomUUID().toString(), "", emptySet())
}
