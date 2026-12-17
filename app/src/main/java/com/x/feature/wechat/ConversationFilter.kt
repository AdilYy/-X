package com.x.feature.wechat

/** 首页会话记录的只读分类条件。 */
internal class ConversationFilter(
        private val kinds: Set<ConversationKind>,
        private val included: Set<String> = emptySet()
) {
    fun accepts(username: String, unread: Int, mutedUnread: Int, official: Boolean): Boolean {
        if (username in included || ConversationKind.ALL in kinds) return true
        if (username in SYSTEM) return false
        val group = isGroup(username)
        return kinds.any { kind -> when (kind) {
            ConversationKind.ALL -> true
            ConversationKind.UNREAD -> unread > 0 || mutedUnread > 0
            ConversationKind.GROUP -> group
            ConversationKind.PRIVATE -> !group && !official
            ConversationKind.OFFICIAL -> !group && official
            ConversationKind.CUSTOM -> false
        } }
    }

    companion object {
        fun isGroup(id: String): Boolean = id.endsWith("@chatroom") || id.endsWith("@im.chatroom")
        private val SYSTEM = setOf("officialaccounts", "service_officialaccounts", "photoaccounts", "message_fold",
                "appbrand_notify_message", "conversationboxservice", "fmessage", "tmessage", "qqmail", "weixin",
                "floatbottle", "medianote", "newsapp", "masssend", "feedsapp", "blogapp")
    }
}
