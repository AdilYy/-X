package com.x.feature.wechat

import com.x.feature.NoticeRenderer
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 当前微信账号的提醒事件和群聊范围。 */
@Serializable
internal data class GroupActivityPolicy(
        val rename: Boolean = true,
        val leave: Boolean = true,
        val local: Set<String> = emptySet(),
        val send: Set<String> = emptySet(),
        val autoSend: Boolean = false,
        val timeFormat: String = "",
        val localTemplates: Map<GroupNotice, String> = emptyMap(),
        val sendTemplates: Map<GroupNotice, String> = emptyMap()
) {
    enum class Route { LOCAL, SEND }

    fun route(room: String): Route? = when {
        !rename && !leave -> null
        autoSend && room in send -> Route.SEND
        room in local -> Route.LOCAL
        else -> null
    }

    fun accepts(change: GroupActivity.Change) = if (change.after == null) leave else rename

    fun deliver(room: String, changes: List<GroupActivity.Change>, memberCount: Int, active: () -> Boolean,
                publicName: (String) -> String,
                insert: (String) -> Unit, submit: (String) -> Unit, now: Long = System.currentTimeMillis() / 1000L) {
        val route = route(room) ?: return
        val events = changes.filter(::accepts)
        if (events.isEmpty() || !active()) return
        val time by lazy { NoticeRenderer.formatTime(timeFormat, now) }
        val groupName by lazy { publicName(room).ifBlank { "本群" } }
        val templates = if (route == Route.SEND) sendTemplates else localTemplates
        fun render(change: GroupActivity.Change): String {
            return change.event.render(templates[change.event], change, memberCount,
                    { time }, { groupName }, { publicName(change.member) })
        }
        when (route) {
            Route.SEND -> {
                val text = events.joinToString("\n", transform = ::render)
                if (active()) submit(text)
            }
            Route.LOCAL -> for (change in events) {
                val text = render(change)
                if (!active()) return
                insert(text)
            }
        }
    }

    private fun validateSettings() {
        require(listOf(local, send).all { rooms -> rooms.size <= 200 && rooms.all(::isWeChatGroup) }) {
            "群成员动态设置无效"
        }
        if (timeFormat.isNotBlank()) {
            require(timeFormat.length <= 64 && runCatching {
                SimpleDateFormat(timeFormat.trim(), Locale.getDefault())
            }.isSuccess) { "时间格式无效，请使用 HH:mm:ss 或 yyyy-MM-dd HH:mm:ss 等格式" }
        }
        localTemplates.forEach { (event, text) -> event.validate(text) }
        sendTemplates.forEach { (event, text) -> event.validate(text) }
    }

    fun save(raw: String, owner: String): String {
        require(owner.isNotBlank())
        validateSettings()
        val values = decode(raw) + (owner to this)
        return Json.encodeToString(values).also { require(it.length <= 16384) { "选择的群聊过多，请减少后重试" } }
    }

    companion object {
        private fun decode(raw: String): Map<String, GroupActivityPolicy> =
                if (raw.isBlank()) emptyMap()
                else {
                    require(raw.length <= 64_000) { "群成员动态设置过大" }
                    Json.decodeFromString<Map<String, GroupActivityPolicy>>(raw)
                }.also { map ->
                    map.forEach { (id, policy) ->
                        require(id.isNotBlank()) { "群成员动态账号无效" }
                        policy.validateSettings()
                    }
                }

        fun read(raw: String, owner: String): GroupActivityPolicy =
                if (owner.isBlank()) GroupActivityPolicy()
                else runCatching { decode(raw)[owner] }.getOrNull() ?: GroupActivityPolicy()

        fun validate(raw: String) { decode(raw) }
    }
}
