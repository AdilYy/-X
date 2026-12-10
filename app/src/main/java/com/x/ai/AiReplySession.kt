package com.x.ai

/** 自动回复在当前账号上线和开启之后的新消息边界。 */
internal class AiReplySession(private val clock: () -> Long = System::currentTimeMillis) {
    private var owner = ""
    private var ready = false
    private var enabled = false
    private var since = Long.MAX_VALUE
    private val conversations = HashMap<String, Long>()

    @Synchronized
    fun update(account: String, online: Boolean, switchedOn: Boolean): Boolean {
        if (owner == account && ready == online && enabled == switchedOn) return false
        owner = account; ready = online; enabled = switchedOn
        since = if (account.isNotBlank() && online && switchedOn) boundary() else Long.MAX_VALUE
        conversations.clear()
        return true
    }

    @Synchronized
    fun restart(talker: String? = null) {
        if (talker == null) { since = if (ready && enabled && owner.isNotBlank()) boundary() else Long.MAX_VALUE; conversations.clear() }
        else conversations[talker] = boundary()
    }

    @Synchronized
    fun active(account: String): Boolean = account.isNotBlank() && owner == account && ready && enabled

    @Synchronized
    fun accepts(account: String, talker: String, at: Long): Boolean = active(account) && at >= maxOf(since, conversations[talker] ?: 0)

    /** 生效边界留五秒宽限，就绪判定稍晚建立时同批到达的消息仍然可以回复。 */
    private fun boundary(): Long = clock() - 5_000L
}
