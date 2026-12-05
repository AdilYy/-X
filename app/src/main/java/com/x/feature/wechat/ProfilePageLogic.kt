package com.x.feature.wechat

import android.content.Intent

/** 资料页 Intent 里的会话与成员 ID 解析。 */
object ProfilePageLogic {

    private val ROOM_KEYS = listOf("Contact_ChatRoomId", "Chat_User", "RoomInfo_Id")
    private val MEMBER_KEYS = listOf("Contact_User", "Contact_Username", "user_name", "UserName")

    /** 资料页 Intent 里可能带 ID 的键。 */
    private val KEYS = arrayOf(
            "Contact_ChatRoomId",
            "Chat_User",
            "RoomInfo_Id",
            "Contact_User",
            "Contact_Username",
            "user_name",
            "UserName"
    )

    /** 读出资料页可能带的 ID。 */
    fun of(intent: Intent?): Map<String, String> {
        if (intent == null) return emptyMap()
        val result = HashMap<String, String>()
        for (key in KEYS) {
            val value = try {
                intent.getStringExtra(key)
            } catch (_: Throwable) {
                null
            }
            if (!value.isNullOrEmpty()) result[key] = value
        }
        return result
    }

    /** 群 ID。 */
    fun room(extras: Map<String, String>): String {
        for (key in ROOM_KEYS) {
            val value = extras[key].orEmpty()
            if (isRoom(value)) return value
        }
        return ""
    }

    /** 成员或好友 ID。 */
    fun member(extras: Map<String, String>): String {
        for (key in MEMBER_KEYS) {
            val value = extras[key].orEmpty()
            if (value.isNotEmpty() && !isRoom(value)) return value
        }
        return ""
    }

    /** 是否群成员资料页。 */
    fun isGroupMember(extras: Map<String, String>): Boolean =
            room(extras).isNotEmpty() && member(extras).isNotEmpty()

    /** 群会话 ID 判定。 */
    fun isRoom(id: String): Boolean =
            id.endsWith("@chatroom") || id.endsWith("@im.chatroom")
}
