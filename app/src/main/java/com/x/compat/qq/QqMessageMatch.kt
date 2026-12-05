package com.x.compat.qq

/** QQ 消息的精确坐标。 */
internal data class QqMessageMatch(val peer: String, val chatType: Int, val id: Long, val seq: Long) {
    fun matches(actual: QqMessageMatch): Boolean = peer.isNotEmpty() && peer == actual.peer &&
            chatType == actual.chatType && (id != 0L || seq != 0L) &&
            (id == 0L || id == actual.id) && (seq == 0L || seq == actual.seq)
}
