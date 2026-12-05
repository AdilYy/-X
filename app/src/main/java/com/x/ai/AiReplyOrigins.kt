package com.x.ai

/** 模块自动回复的入库身份。 */
internal class AiReplyOrigins {
    private val active = ThreadLocal<Pair<String, String>>()
    private val messages = HashMap<Pair<String, String>, MutableSet<Long>>()

    fun <T> sending(owner: String, talker: String, block: () -> T): T {
        val previous = active.get()
        active.set(owner to talker)
        try { return block() }
        finally { if (previous == null) active.remove() else active.set(previous) }
    }

    @Synchronized fun outgoing(owner: String, talker: String, id: Long): Boolean {
        if (id <= 0) return false
        val key = owner to talker
        if (active.get() == key) messages.getOrPut(key) { HashSet() }.add(id)
        return id in messages[key].orEmpty()
    }

    @Synchronized fun ids(owner: String, talker: String): Set<Long> = messages[owner to talker]?.toSet().orEmpty()
    @Synchronized fun clear() { messages.clear() }
}
