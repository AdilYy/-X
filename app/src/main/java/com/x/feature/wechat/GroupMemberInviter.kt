package com.x.feature.wechat

/** 从当前群的成员记录中匹配邀请人，优先显示联系人名称。 */
internal object GroupMemberInviter {

    const val NO_RECORD = "无记录"
    const val SELF_JOINED = "自行进群"
    private const val MEMBER_USERNAME = 1
    private const val MEMBER_NICKNAME = 2
    private const val MEMBER_INVITER = 4

    /** 邀请人原始 ID 与展示名；无记录或自行进群时 ID 为空。 */
    data class Inviter(val username: String = "", val label: String = NO_RECORD)

    fun resolve(roomData: ByteArray, memberId: String, contactName: (String) -> String): Inviter {
        if (memberId.isBlank() || ProfilePageLogic.isRoom(memberId)) return Inviter()
        val room = ProtoReader(roomData)
        val nicknames = HashMap<String, ProtoReader.Field>()
        var inviter = ""
        for (field in room.fields()) {
            if (field.number != 1 || field.wire != 2) continue
            val member = room.fields(field)
            fun text(number: Int) = member.lastOrNull { it.number == number && it.wire == 2 }
            val username = text(MEMBER_USERNAME)?.let(room::string)?.trim() ?: continue
            if (username == memberId) {
                inviter = text(MEMBER_INVITER)?.let(room::string).orEmpty().trim()
            } else {
                text(MEMBER_NICKNAME)?.let { nicknames[username] = it }
            }
        }
        if (inviter.isBlank() || ProfilePageLogic.isRoom(inviter)) return Inviter()
        if (inviter == memberId) return Inviter(label = SELF_JOINED)
        val name = WeChatNames.clean(contactName(inviter))
        if (name.isNotEmpty() && name != inviter) return Inviter(inviter, name)
        val label = nicknames[inviter]?.let(room::string)?.let(WeChatNames::clean).orEmpty()
                .ifBlank { inviter }
        return Inviter(inviter, label)
    }
}
