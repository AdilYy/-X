package com.x.ai

import android.os.Handler
import android.os.Looper
import com.x.diagnostics.XDiagnostics
import com.x.feature.FeatureContext
import com.x.feature.wechat.ChatBinding
import com.x.feature.wechat.FeatureSwitch
import com.x.feature.wechat.HostWriteApi
import com.x.feature.wechat.RepeatLogic
import com.x.feature.wechat.VoiceHostSend
import com.x.feature.wechat.WeChatFeatures
import com.x.feature.wechat.WeChatNetQueue
import com.x.host.SelfAccount
import java.util.concurrent.Executors
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal object AiRuntime {
    @Volatile var current: AiService? = null
        private set

    @Synchronized fun bind(context: FeatureContext): AiService {
        current?.let { return it }
        return AiService(context).also { current = it }
    }

    fun cancelAll() { current?.cancel() }

    @Synchronized fun reset() { current?.close(); current = null }
}

private data class AiGenerationOutcome(
        val session: AiGenerationEngine.Session,
        val text: String,
        val stats: AiSummaryStats?
)

/** 宿主中的 AI 任务、消息读取和自动回复。 */
internal class AiService(private val context: FeatureContext) {
    private val app = requireNotNull(context.appContext).applicationContext
    private val store = AiStore(app)
    private val generator = AiGenerationEngine(store)
    private val summaryCache = AiSummaryCache()
    @Volatile private var summaryCacheConfig: List<String?>? = null
    private val messages = HostWriteApi(context)
    private val main = Handler(Looper.getMainLooper())
    private val work = AiWorkQueue({ check(main.post(it)) { "宿主主线程不可用" } })
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "X-AI-delay").apply { isDaemon = true } }
    private val knownAccount = AtomicReference(SelfAccount.wxid(app))
    @Volatile var textConstructor: java.lang.reflect.Constructor<*>? = null
    private val replyStates = object : LinkedHashMap<Pair<String, String>, AiReplyState>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, AiReplyState>?): Boolean = size > 128
    }
    private val replyObservers = CopyOnWriteArrayList<() -> Unit>()
    private val origins = AiReplyOrigins()
    private val replySession = AiReplySession()

    fun replyAccountStatus(ready: Boolean) {
        if (replySession.update(account(), ready, enabled(AiTask.REPLY))) replies.cancelAll()
        if (!ready) origins.clear()
    }

    fun refreshReplySession(): Boolean {
        val method = context.target("ai_account_ready")
        val ready = runCatching { method?.invoke(null) == true }.getOrDefault(false)
        replyAccountStatus(ready)
        return ready
    }

    fun clearReplyContext(owner: String, talker: String?, callback: (Result<Unit>) -> Unit): AiCancellation {
        if (talker == null) replies.cancelAll() else replies.cancel(owner, talker)
        return work.submit(block = {
            check(owner == account()) { "当前登录账号已变化" }
            store.clearContext(owner, talker)
            if (talker == null) replies.cancelAll() else replies.cancel(owner, talker)
            replySession.restart(talker)
        }, callback = callback)
    }

    fun observeReplies(owner: String, callback: (Map<String, AiReplyState>) -> Unit): AiCancellation {
        val active = AtomicBoolean(true)
        val deliver: () -> Unit = {
            val snapshot = synchronized(replyStates) { replyStates.filterKeys { it.first == owner }.mapKeys { it.key.second } }
            main.post { if (active.get() && knownAccount.get() == owner) callback(snapshot) }
        }
        replyObservers.add(deliver)
        deliver()
        return AiCancellation { active.set(false); replyObservers.remove(deliver) }
    }

    fun replySelected(owner: String, talker: String): Boolean = owner == account() && talker in store.contacts(owner)

    fun setReplySelected(owner: String, talker: String, selected: Boolean, callback: (Result<Boolean>) -> Unit): AiCancellation =
            work.submit(block = {
                check(owner.isNotBlank() && owner == account()) { "当前登录账号已变化" }
                check(!selected || messages.aiConversationAllowed(owner, talker)) { "该对象已不是可选好友或群聊" }
                val contacts = store.contacts(owner)
                store.setContacts(owner, if (selected) contacts + talker else contacts - talker)
                replies.cancel(owner, talker)
                replySession.restart(talker)
                selected
            }, callback = callback)

    fun account(): String {
        val owner = SelfAccount.wxid(app)
        if (knownAccount.getAndSet(owner) != owner) { cancel(); origins.clear(); summaryCache.clear() }
        return owner
    }

    fun enabled(task: AiTask): Boolean = FeatureSwitch.on(context.config, when (task) {
        AiTask.SUMMARY -> WeChatFeatures.AI_SUMMARY.configKey
        // 单条总结入口已移除，READ 只作为自动回复与连接测试的一次性任务，跟随自动回复开关。
        AiTask.READ, AiTask.REPLY -> WeChatFeatures.AI_REPLY.configKey
    }, false)

    fun selectable(talker: String): Boolean = runCatching { messages.aiConversationAllowed(account(), talker) }.getOrDefault(false)
    fun conversation(talker: String, callback: (Result<AiConversationState>) -> Unit): AiCancellation {
        val owner = account()
        return work.submit(block = {
            val name = messages.aiName(owner, talker)
            val allowed = messages.aiConversationAllowed(owner, talker)
            AiConversationState(name, allowed, talker in store.contacts(owner))
        }) { response -> callback(response.mapCatching { check(owner == account()) { "当前登录账号已变化" }; it }) }
    }

    private fun allowed(owner: String, talker: String): Boolean =
            owner.isNotBlank() && owner == account() && refreshReplySession() && replySession.active(owner) && talker != owner && AiText.conversation(talker) &&
                    enabled(AiTask.REPLY) && talker in store.contacts(owner)

    private val replies = AutoReplyCoordinator(
            account = ::account,
            allowed = ::allowed,
            schedule = { delay, action ->
                val future = timer.schedule(action, delay, TimeUnit.MILLISECONDS)
                AiCancellation { future.cancel(false) }
            },
            generate = { owner, talker, batch, callback ->
                generate(AiTask.REPLY, talker, null, onMain = false, reply = batch) { result ->
                    callback(if (owner == account()) result else Result.failure(IllegalStateException("当前登录账号已变化")))
                }
            },
            send = { owner, talker, batch, text, stillValid ->
                runCatching {
                    check(allowed(owner, talker))
                    check(messages.aiConversationAllowed(owner, talker) && messages.aiCanReply(owner, talker, batch, origins.ids(owner, talker))) { "会话已有更新，取消旧回复" }
                    val senders = batch.targets.map { it.sender }.distinct().filter { it.isNotBlank() }
                    val mentions = if (AiText.groupChat(talker)) senders else emptyList()
                    val body = if (mentions.isEmpty()) text else mentions.joinToString(" ") { "@${messages.aiName(owner, it, talker)}\u2005" } + " " + text
                    val source = if (mentions.isEmpty()) null else "<msgsource><atuserlist>${mentions.joinToString(",") { xmlText(it) }}</atuserlist></msgsource>"
                    VoiceHostSend.onHost {
                        check(allowed(owner, talker) && stillValid())
                        check(messages.aiConversationAllowed(owner, talker) && messages.aiCanReply(owner, talker, batch, origins.ids(owner, talker))) { "会话已有更新，取消旧回复" }
                        check(allowed(owner, talker) && stillValid())
                        check(WeChatNetQueue.ready()) { "文本发送队列尚未就绪" }
                        val ctor = requireNotNull(textConstructor)
                        origins.sending(owner, talker) { WeChatNetQueue.send(ctor.newInstance(talker, body, 1, 0, 0L, source)) }
                    }
                }.getOrDefault(false)
            },
            ready = { textConstructor != null && WeChatNetQueue.ready() },
            stateChanged = { owner, talker, state ->
                synchronized(replyStates) { replyStates[owner to talker] = state }
                replyObservers.forEach { it() }
            },
            outcome = { submitted ->
                if (submitted) XDiagnostics.hit(context.diagnostics, WeChatFeatures.AI_REPLY.id)
                else XDiagnostics.fail(WeChatFeatures.AI_REPLY.id)
            }
    )
    private val stopObservingAccount = SelfAccount.observe(app) { account() }

    fun received(info: ChatBinding.MessageInfo, mentions: (Any, String) -> Boolean) {
        val talker = info.talker ?: return
        val owner = account()
        if (info.isSend == 1 && origins.outgoing(owner, talker, info.msgId)) return
        if (talker !in store.contacts(owner)) return
        if (!refreshReplySession() || !replySession.active(owner)) return
        val at = info.createTimeMillis
        if (!replySession.accepts(owner, talker, at) || at < store.contextSince(owner, talker)) return
        val group = AiText.groupChat(talker)
        val text = info.content.orEmpty()
        val sender = if (group && text.contains(":\n")) text.substringBefore(":\n") else ""
        val atMe = group && info.isSend == 0 && info.type == 1 && mentions(info.raw, owner)
        replies.receive(owner, talker, info.msgId, at,
                info.isSend == 1, info.type == 1 && text.isNotBlank(), atMe, sender,
                if (group) text.substringAfter(":\n", "") else text)
    }

    fun conversations(contacts: Boolean = false, callback: (Result<List<AiConversation>>) -> Unit): AiCancellation {
        val owner = account()
        return work.submit(block = { messages.aiConversations(owner, contacts) }) { response ->
            callback(response.mapCatching { check(owner == account()) { "当前登录账号已变化" }; it })
        }
    }

    fun generate(
            task: AiTask, talker: String, text: String?, range: AiTimeRange? = null,
            onMain: Boolean = true, reply: AiReplyBatch? = null, style: AiSummaryStyle = AiSummaryStyle.SMART,
            progress: (String) -> Unit = {}, statistics: (AiSummaryStats) -> Unit = {}, callback: (Result<String>) -> Unit
    ): AiCancellation {
        val owner = account()
        val usage = AiUsageStore(app)
        val call = AiCall(recordRequest = usage::recordRequest, recordUsage = { usage.record(it) })
        return work.submit(call, onMain, {
            check(owner.isNotBlank() && owner == account()) { "请先登录微信" }
            check(enabled(task)) { "请先开启${task.title}" }
            val capability = task.capability()
            val generation = generator.prepare(capability)
            if (task == AiTask.SUMMARY) synchronized(summaryCache) {
                if (summaryCacheConfig != generation.snapshot) {
                    summaryCache.clear()
                    summaryCacheConfig = generation.snapshot
                }
            }
            if (task != AiTask.READ) check(messages.aiConversationAllowed(owner, talker)) { "请选择好友私聊或群聊" }
            fun verify() {
                call.check()
                check(owner == account() && enabled(task)) { "账号或功能开关已变化，本次任务已取消" }
            }
            val report: (String) -> Unit = { value -> main.post { if (runCatching { verify() }.isSuccess) progress(value) } }
            call.requestStage = report
            val cacheNamespace = AiSummaryCache.key(generation.snapshot.joinToString("\u0000"),
                    "$owner:$talker:${generation.resolved.profile.id}:${generation.resolved.model.id}:${generation.resolved.profile.settings.format}", "", 0)
            val processor = AiSummaryProcessor(generate = { input, instruction ->
                verify()
                generator.generate(generation, call, if (task == AiTask.REPLY) AiTask.READ else task,
                        input, instruction = instruction, verify = ::verify)
            }, check = ::verify, progress = report, parallel = 2,
                    generateLimited = { input, instruction, maxOutputTokens ->
                        verify()
                        generator.generate(generation, call, if (task == AiTask.REPLY) AiTask.READ else task,
                                input, instruction = instruction, maxOutputTokens = maxOutputTokens, verify = ::verify)
                    }, cache = if (task == AiTask.SUMMARY) summaryCache else null, cacheNamespace = cacheNamespace)
            var stats: AiSummaryStats? = null
            val result = when (task) {
                AiTask.READ -> processor.summarize(sequenceOf(requireNotNull(text) { "请选择或输入消息内容" }), task.instruction)
                AiTask.SUMMARY -> {
                    val time = requireNotNull(range) { "请选择总结起止时间" }
                    var count = 0
                    var readableCount = 0
                    var transformNanos = 0L
                    var queryBatches = 0
                    var databaseRows = 0L
                    var queryNanos = 0L
                    var cursorNanos = 0L
                    val summaryStarted = System.nanoTime()
                    val collector = AiSummaryCollector(owner, talker, { id, group -> messages.aiName(owner, id, group) })
                    report("正在扫描微信聊天记录")
                    val lines = messages.aiSummarySequence(owner, talker, time, onPage = { rows, queryTime, cursorTime ->
                        queryBatches++
                        databaseRows += rows
                        queryNanos += queryTime
                        cursorNanos += cursorTime
                    }, cancelled = ::verify).mapNotNull {
                        count++
                        if (count % 256 == 0) report("已读取 $count 条消息")
                        val transformStarted = System.nanoTime()
                        val value = collector.add(it)
                        transformNanos += System.nanoTime() - transformStarted
                        if (value != null) readableCount++
                        value
                    }
                    val iterator = lines.iterator()
                    try {
                        (if (iterator.hasNext()) processor.summarize(iterator.asSequence(), task.instruction + "\n总结时段：${time.label()}\n" + style.instruction,
                                style.outputTokens)
                        else {
                            require(collector.snapshot().messages > 0) { "所选时间内没有可读取的聊天消息" }
                            "【内容说明】\n所选时段没有可总结的文字内容，以下展示消息统计。图片、视频及语音内容未读取。"
                        }).also { stats = collector.snapshot() }
                    } finally {
                        val elapsedMillis = (System.nanoTime() - summaryStarted) / 1_000_000
                        com.x.core.XLog.i("X/AI-Summary", "summary rows=$databaseRows queryBatches=$queryBatches messages=$count readable=$readableCount queryMs=${queryNanos / 1_000_000} cursorMs=${cursorNanos / 1_000_000} transformMs=${transformNanos / 1_000_000} totalMs=$elapsedMillis requests=${call.requestCount.get()} cacheHits=${processor.cacheHitCount} contextRetries=${call.contextRejectionCount.get()} timeouts=${call.timeoutCount.get()}")
                    }
                }
                AiTask.REPLY -> {
                    val target = requireNotNull(reply)
                    check(allowed(owner, talker) && messages.aiCanReply(owner, talker, target, origins.ids(owner, talker))) { "回复目标已变化" }
                    val names = HashMap<String, String>()
                    fun name(id: String): String = names.getOrPut(id) { messages.aiName(owner, id, talker.takeIf(AiText::groupChat)) }
                    val input = AiText.replyInput(messages.aiReplyMessages(owner, talker, target.latest, store.replyContext(), store.contextSince(owner, talker)), target, AiText.groupChat(talker),
                            speaker = { message -> if (message.outgoing) "我" else AiMessageContent.sender(message, owner, talker)
                                    .takeIf(String::isNotBlank)?.let(::name) ?: "群成员（身份未知）" }, name = ::name)
                    try { generator.generate(generation, call, task, input, store.prompt(), verify = ::verify) }
                    catch (_: AiContextLimitException) {
                        val compact = processor.summarize(sequenceOf(input), "保留对方提问及必要上下文，压缩冗余背景，不代替用户回答。")
                        generator.generate(generation, call, task, compact, store.prompt(), verify = ::verify)
                    }
                }
            }
            check(owner == account() && enabled(task) && generation.snapshot == store.snapshot()) { "账号、开关或接口配置已变化，本次结果已取消" }
            call.check()
            AiGenerationOutcome(generation, result, stats)
        }) { response ->
            callback(response.mapCatching { outcome ->
                call.check()
                check(owner == account() && enabled(task) && outcome.session.snapshot == store.snapshot()) { "账号、开关或接口配置已变化，本次结果已取消" }
                if (task == AiTask.SUMMARY) XDiagnostics.hit(context.diagnostics, WeChatFeatures.AI_SUMMARY.id)
                outcome.stats?.let(statistics)
                outcome.text
            })
        }
    }

    fun sendResult(owner: String, talker: String, text: String, callback: (Result<Boolean>) -> Unit): AiCancellation =
            work.submit(block = {
                check(owner == account() && owner.isNotBlank() && enabled(AiTask.SUMMARY)) { "账号或功能开关已变化" }
                check(text.isNotBlank())
                check(messages.aiConversationAllowed(owner, talker)) { "原会话已不可用" }
                VoiceHostSend.onHost {
                    check(owner == account() && enabled(AiTask.SUMMARY)) { "账号或功能开关已变化" }
                    check(WeChatNetQueue.ready()) { "文本发送队列尚未就绪" }
                    val ctor = requireNotNull(textConstructor) { "文本发送接口未就绪" }
                    WeChatNetQueue.send(ctor.newInstance(talker, text, 1, 0, 0L, null))
                }
            }, callback = callback)

    private fun xmlText(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun sendImageResult(owner: String, talker: String, activity: android.app.Activity, source: java.io.File,
                        callback: (Result<Boolean>) -> Unit): AiCancellation = work.submit(block = {
        check(owner.isNotBlank() && owner == account() && enabled(AiTask.SUMMARY)) { "账号或功能开关已变化" }
        check(messages.aiConversationAllowed(owner, talker)) { "原会话已不可用" }
        check(source.isFile && source.length() > 0) { "总结图片已失效，请切回文字重新生成图片" }
        val directory = java.io.File(app.cacheDir, "x-summary-send").apply { check(mkdirs() || isDirectory) }
        directory.listFiles()?.filter { it.name.endsWith(".png") && it.lastModified() < System.currentTimeMillis() - 86_400_000 }
                ?.forEach { it.delete() }
        val image = java.io.File(directory, "${java.util.UUID.randomUUID()}.png")
        try {
            source.inputStream().use { input -> image.outputStream().use { input.copyTo(it) } }
            val submitted = VoiceHostSend.onHost {
                check(owner == account() && enabled(AiTask.SUMMARY)) { "账号或功能开关已变化" }
                check(messages.aiConversationAllowed(owner, talker)) { "原会话已不可用" }
                RepeatLogic.sendImage(activity, talker, image)
            }
            if (!submitted) image.delete()
            submitted
        } catch (error: Exception) { image.delete(); throw error }
    }, callback = callback)

    fun cancel() {
        replies.cancelAll()
        work.cancelAll()
        replySession.restart()
    }

    fun clearSummaryCache() { summaryCache.clear(); summaryCacheConfig = null }

    fun close() { stopObservingAccount(); replies.cancelAll(); origins.clear(); clearSummaryCache(); replyObservers.clear(); work.close(); timer.shutdownNow() }
}
