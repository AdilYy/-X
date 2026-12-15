package com.x.ai

import com.x.core.XLog

/** 一条自动回复的结局：已发送、被新消息取消、模型未给出内容、发送未成功。 */
internal enum class AiReplyOutcome { SENT, CANCELED, GENERATE_FAILED, SEND_FAILED }

/** 回复在提交前发现账号、开关或会话已变化，本次回复作废。 */
internal class AiReplyCanceled(message: String) : IllegalStateException(message)

/** 按账号和会话逐条处理新文字与真实提及。 */
internal class AutoReplyCoordinator(
        private val account: () -> String,
        private val allowed: (String, String) -> Boolean,
        private val schedule: (Long, () -> Unit) -> AiCancellation,
        private val generate: (String, String, AiReplyBatch, (Result<String>) -> Unit) -> AiCancellation,
        private val send: (String, String, AiReplyBatch, String, () -> Boolean) -> Boolean,
        private val clock: () -> Long = System::currentTimeMillis,
        private val outcome: (AiReplyOutcome) -> Unit = {},
        private val ready: () -> Boolean = { true },
        private val stateChanged: (String, String, AiReplyState, Int) -> Unit = { _, _, _, _ -> }
) {
    private data class Key(val owner: String, val talker: String)
    private class Work(val batch: AiReplyBatch) {
        var dispatch: AiCancellation? = null
        var request: AiCancellation? = null
        var armed = false
        var started = false
        var completed = false
        var waits = 0
        fun cancel() { dispatch?.cancel(); request?.cancel() }
    }
    private val lock = Any()
    private val pending = HashMap<Key, java.util.ArrayDeque<Work>>()
    private val seen = object : LinkedHashMap<Pair<Key, Long>, Boolean>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Key, Long>, Boolean>?): Boolean = size > 4096
    }

    fun receive(owner: String, talker: String, message: Long, at: Long, outgoing: Boolean, trigger: Boolean = true,
                 mentioned: Boolean = false, sender: String = "", text: String = "", type: Int = 1, mediaPath: String = "", rawContent: String? = null) {
        fun drop(reason: String) = XLog.trace(TAG, "忽略消息 owner=${owner.take(32)} talker=${talker.take(64)} msg=$message type=${type and 65535} reason=$reason")
        if (owner.isBlank()) { drop("账号为空"); return }
        if (owner != account()) { drop("账号已变化"); return }
        if (!AiText.conversation(talker)) { drop("会话不可回复"); return }
        if (message <= 0) { drop("消息号无效"); return }
        val key = Key(owner, talker)
        if (outgoing) { XLog.trace(TAG, "收到本人消息，取消旧回复 talker=${talker.take(64)} msg=$message"); cancel(owner, talker); return }
        if (!trigger) { drop("消息没有可回复内容"); return }
        if (!allowed(owner, talker)) { drop("自动回复未启用或会话未选中"); return }
        if (AiText.groupChat(talker)) {
            if (!mentioned) { drop("群聊未@我"); return }
            if (!AiText.singleChat(sender) || sender == owner) { drop("群聊发送者无效"); return }
        }
        val now = clock()
        if (at > now + 5000) { drop("消息时间在未来"); return }
        if (now - at > 120_000) { drop("消息超过触发窗口"); return }
        val first = synchronized(lock) {
            if (seen.put(key to message, true) != null || pending[key]?.any { it.batch.latest.id == message } == true) {
                drop("消息已处理")
                return
            }
            val queue = pending.getOrPut(key) { java.util.ArrayDeque() }
            queue.addLast(Work(AiReplyBatch(listOf(AiReplyTarget(message, at, sender, text, type, mediaPath, rawContent)))))
            if (queue.size > 1) stateChanged(owner, talker, AiReplyState.BUSY, queue.size)
            queue.first()
        }
        XLog.trace(TAG, "接收自动回复 owner=${owner.take(32)} talker=${talker.take(64)} msg=$message type=${type and 65535} queued=${synchronized(lock) { pending[key]?.size ?: 1 }}")
        arm(key, first)
    }

    private fun valid(key: Key, work: Work): Boolean = key.owner == account() && allowed(key.owner, key.talker) &&
            synchronized(lock) { pending[key]?.peekFirst() === work }

    private fun arm(key: Key, work: Work, wait: Long = 0) {
        synchronized(lock) {
            if (pending[key]?.peekFirst() !== work || work.armed || work.started) return
            work.armed = true
            stateChanged(key.owner, key.talker, if (wait > 0) AiReplyState.UNAVAILABLE else AiReplyState.WAITING, pending[key]?.size ?: 1)
        }
        val dispatch = try { schedule(wait) { begin(key, work) } }
        catch (_: Exception) { finish(key, work, AiReplyOutcome.SEND_FAILED); return }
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
                stateChanged(key.owner, key.talker, AiReplyState.GENERATING, pending[key]?.size ?: 1)
                true
            }
        }
        if (!start) {
            val giveUp = synchronized(lock) { work.waits += 1; work.waits > 60 }
            if (giveUp) {
                XLog.w(TAG, "等待发送通道超时，放弃该条回复")
                finish(key, work, AiReplyOutcome.SEND_FAILED)
            } else arm(key, work, 1000)
            return
        }
        val request = try {
            generate(key.owner, key.talker, work.batch) { response ->
                if (!valid(key, work)) { discard(key, work); return@generate }
                synchronized(lock) {
                    if (pending[key]?.peekFirst() !== work || work.completed) return@generate
                    work.completed = true
                }
                val text = runCatching { response.getOrNull()?.let(AiText::autoReply) }.getOrNull()
                if (text == null) XLog.w(TAG, "回复未生成：${response.exceptionOrNull()?.message ?: "模型返回空内容"}")
                val result = when {
                    text == null -> AiReplyOutcome.GENERATE_FAILED
                    !valid(key, work) -> AiReplyOutcome.CANCELED
                    else -> try {
                        val submitted = send(key.owner, key.talker, work.batch, text) { valid(key, work) }
                        if (!submitted) XLog.w(TAG, "回复未提交：发送未成功")
                        if (submitted) AiReplyOutcome.SENT else AiReplyOutcome.SEND_FAILED
                    } catch (error: Throwable) {
                        failedError(error)
                    }
                }
                finish(key, work, result)
            }
        } catch (error: Exception) {
            XLog.w(TAG, "生成任务启动失败 talker=${key.talker.take(64)} msg=${work.batch.latest.id} error=${error.message ?: error.javaClass.simpleName}")
            finish(key, work, AiReplyOutcome.SEND_FAILED)
            return
        }
        synchronized(lock) {
            if (pending[key]?.peekFirst() === work && !work.completed) work.request = request else request.cancel()
        }
    }

    /** 提交阶段的异常按「会话已更新」与「真失败」分开，前者只是取消。 */
    private fun failedError(error: Throwable): AiReplyOutcome {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is AiReplyCanceled) return AiReplyOutcome.CANCELED
            val next = cause.cause
            cause = if (next === cause) null else next
        }
        XLog.w(TAG, "回复未提交：${error.cause?.message ?: error.message ?: error.javaClass.simpleName}")
        return AiReplyOutcome.SEND_FAILED
    }

    private fun finish(key: Key, work: Work, result: AiReplyOutcome) {
        val next = synchronized(lock) {
            val queue = pending[key] ?: return
            if (queue.peekFirst() !== work) return
            queue.removeFirst()
            if (queue.isEmpty()) pending.remove(key)
            stateChanged(key.owner, key.talker, when (result) {
                AiReplyOutcome.SENT -> AiReplyState.SENT
                AiReplyOutcome.CANCELED -> AiReplyState.CANCELED
                else -> AiReplyState.FAILED
            }, queue.size)
            queue.peekFirst()
        }
        work.cancel()
        outcome(result)
        XLog.trace(TAG, "自动回复结束 owner=${key.owner.take(32)} talker=${key.talker.take(64)} msg=${work.batch.latest.id} outcome=$result")
        if (next != null) arm(key, next)
    }

    fun cancel(owner: String, talker: String) {
        val queue = synchronized(lock) {
            pending.remove(Key(owner, talker))?.also { stateChanged(owner, talker, AiReplyState.CANCELED, 0) }
        }
        queue?.forEach { it.cancel() }
    }

    private fun discard(key: Key, work: Work) {
        val queue = synchronized(lock) {
            if (pending[key]?.peekFirst() !== work) return
            pending.remove(key)?.also { stateChanged(key.owner, key.talker, AiReplyState.CANCELED, 0) }
        }
        queue?.forEach { it.cancel() }
    }

    fun cancelAll() {
        val queues = synchronized(lock) {
            pending.entries.map { (key, queue) -> stateChanged(key.owner, key.talker, AiReplyState.CANCELED, 0); queue.toList() }
                    .also { pending.clear() }
        }
        queues.flatten().forEach { it.cancel() }
    }

    private companion object {
        const val TAG = "X/AutoReply"
    }
}
