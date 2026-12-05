package com.x.ai

/** 按账号和会话逐条处理新文字与真实提及。 */
internal class AutoReplyCoordinator(
        private val account: () -> String,
        private val allowed: (String, String) -> Boolean,
        private val schedule: (Long, () -> Unit) -> AiCancellation,
        private val generate: (String, String, AiReplyBatch, (Result<String>) -> Unit) -> AiCancellation,
        private val send: (String, String, AiReplyBatch, String, () -> Boolean) -> Boolean,
        private val clock: () -> Long = System::currentTimeMillis,
        private val outcome: (Boolean) -> Unit = {},
        private val ready: () -> Boolean = { true },
        private val stateChanged: (String, String, AiReplyState) -> Unit = { _, _, _ -> }
) {
    private data class Key(val owner: String, val talker: String)
    private class Work(val batch: AiReplyBatch) {
        var dispatch: AiCancellation? = null
        var request: AiCancellation? = null
        var armed = false
        var started = false
        var completed = false
        fun cancel() { dispatch?.cancel(); request?.cancel() }
    }
    private val lock = Any()
    private val pending = HashMap<Key, java.util.ArrayDeque<Work>>()
    private val seen = object : LinkedHashMap<Pair<Key, Long>, Boolean>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Key, Long>, Boolean>?): Boolean = size > 4096
    }

    fun receive(owner: String, talker: String, message: Long, at: Long, outgoing: Boolean, trigger: Boolean = true,
                mentioned: Boolean = false, sender: String = "", text: String = "") {
        if (owner.isBlank() || owner != account() || !AiText.conversation(talker) || message <= 0) return
        val key = Key(owner, talker)
        if (outgoing) { cancel(owner, talker); return }
        if (!trigger || !allowed(owner, talker)) return
        if (AiText.groupChat(talker) && (!mentioned || !AiText.singleChat(sender) || sender == owner)) return
        val now = clock()
        if (at > now + 5000 || now - at > 120_000) return
        val first = synchronized(lock) {
            if (seen.put(key to message, true) != null || pending[key]?.any { it.batch.latest.id == message } == true) return
            val queue = pending.getOrPut(key) { java.util.ArrayDeque() }
            queue.addLast(Work(AiReplyBatch(listOf(AiReplyTarget(message, at, sender, text)))))
            if (queue.size > 1) stateChanged(owner, talker, AiReplyState.BUSY)
            queue.first()
        }
        arm(key, first)
    }

    private fun valid(key: Key, work: Work): Boolean = key.owner == account() && allowed(key.owner, key.talker) &&
            synchronized(lock) { pending[key]?.peekFirst() === work }

    private fun arm(key: Key, work: Work, wait: Long = 0) {
        synchronized(lock) {
            if (pending[key]?.peekFirst() !== work || work.armed || work.started) return
            work.armed = true
            stateChanged(key.owner, key.talker, if (wait > 0) AiReplyState.UNAVAILABLE else AiReplyState.WAITING)
        }
        val dispatch = try { schedule(wait) { begin(key, work) } }
        catch (_: Exception) { finish(key, work, false); return }
        synchronized(lock) {
            if (pending[key]?.peekFirst() === work && work.armed) work.dispatch = dispatch else dispatch.cancel()
        }
    }

    private fun begin(key: Key, work: Work) {
        if (!valid(key, work)) { discard(key, work); return }
        val start = synchronized(lock) {
            if (pending[key]?.peekFirst() !== work || work.started) return
            work.armed = false
            work.dispatch = null
            if (!ready()) false else {
                work.started = true
                stateChanged(key.owner, key.talker, AiReplyState.GENERATING)
                true
            }
        }
        if (!start) { arm(key, work, 1000); return }
        val request = try {
            generate(key.owner, key.talker, work.batch) { response ->
                if (!valid(key, work)) { discard(key, work); return@generate }
                synchronized(lock) {
                    if (pending[key]?.peekFirst() !== work || work.completed) return@generate
                    work.completed = true
                }
                val text = response.mapCatching(AiText::autoReply).getOrNull()
                val submitted = runCatching {
                    text != null && valid(key, work) && send(key.owner, key.talker, work.batch, text) { valid(key, work) }
                }.getOrDefault(false)
                finish(key, work, submitted)
            }
        } catch (_: Exception) { finish(key, work, false); return }
        synchronized(lock) {
            if (pending[key]?.peekFirst() === work && !work.completed) work.request = request else request.cancel()
        }
    }

    private fun finish(key: Key, work: Work, submitted: Boolean) {
        val next = synchronized(lock) {
            val queue = pending[key] ?: return
            if (queue.peekFirst() !== work) return
            queue.removeFirst()
            if (queue.isEmpty()) pending.remove(key)
            stateChanged(key.owner, key.talker, if (submitted) AiReplyState.SENT else AiReplyState.FAILED)
            queue.peekFirst()
        }
        work.cancel()
        outcome(submitted)
        if (next != null) arm(key, next)
    }

    fun cancel(owner: String, talker: String) {
        val queue = synchronized(lock) {
            pending.remove(Key(owner, talker))?.also { stateChanged(owner, talker, AiReplyState.CANCELED) }
        }
        queue?.forEach { it.cancel() }
    }

    private fun discard(key: Key, work: Work) {
        val queue = synchronized(lock) {
            if (pending[key]?.peekFirst() !== work) return
            pending.remove(key)?.also { stateChanged(key.owner, key.talker, AiReplyState.CANCELED) }
        }
        queue?.forEach { it.cancel() }
    }

    fun cancelAll() {
        val queues = synchronized(lock) {
            pending.entries.map { (key, queue) -> stateChanged(key.owner, key.talker, AiReplyState.CANCELED); queue.toList() }
                    .also { pending.clear() }
        }
        queues.flatten().forEach { it.cancel() }
    }
}
