package com.x.feature.wechat

import android.os.SystemClock
import com.x.ai.AiRuntime
import com.x.config.XSettings
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.host.SelfAccount
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 完整成员快照中的退群与群昵称变化。 */
internal object GroupActivity {
    class Source(val members: String, val data: ByteArray) {
        fun same(other: Source?) = other != null && members == other.members && data.contentEquals(other.data)
    }

    data class Change(val member: String, val before: String, val after: String?) {
        val event: GroupNotice get() = if (after == null) GroupNotice.LEAVE else GroupNotice.RENAME
    }

    /** 前台打开会话时优先检查，后台消息合并为每群每分钟一次。 */
    fun checkDelay(opened: Boolean, queued: Boolean, pending: Int, last: Long?, now: Long): Long? {
        if (!opened && queued || !queued && pending >= (if (opened) 16 else 12)) return null
        val cooldown = if (opened) 5000L else 60000L
        return maxOf(1200L, (last ?: -cooldown) + cooldown - now)
    }

    fun snapshot(account: String, memberList: String, data: ByteArray): Map<String, String>? {
        if (memberList.length > 128_000 || data.size > 1_048_576) return null
        val ids = HashSet<String>()
        for (id in memberList.splitToSequence(';')) {
            if (id.isBlank()) continue
            if (!ids.add(id) || ids.size > 1000) return null
        }
        if (account !in ids) return null
        val room = ProtoReader(data)
        val names = HashMap<String, String>(ids.size)
        for (field in room.fields()) {
            if (field.number != 1 || field.wire != 2) continue
            val member = room.fields(field)
            fun text(tag: Int) = member.lastOrNull { it.number == tag && it.wire == 2 }?.let(room::string).orEmpty()
            val id = text(1)
            if (id !in ids || names.containsKey(id)) return null
            names[id] = WeChatNames.clean(text(2)).takeUnless { it == id }.orEmpty()
        }
        return names.takeIf { it.size == ids.size }
    }

    fun changes(previous: Map<String, String>?, current: Map<String, String>, account: String): List<Change> {
        if (previous == null || account !in previous || account !in current) return emptyList()
        val changes = mutableListOf<Change>()
        for ((member, before) in previous) {
            val after = current[member]
            if (member == account || before == after) continue
            changes.add(Change(member, before, after))
            if (changes.size > 3) return emptyList()
        }
        return changes
    }
}

/** 每个账号独立建立基准，连续两次出现的同一项变化才生成提示。 */
internal class GroupActivityTracker(private val policy: GroupActivityPolicy = GroupActivityPolicy()) {
    private class Snapshot(val names: Map<String, String>, val source: GroupActivity.Source?)
    private val snapshots = LinkedHashMap<String, Snapshot>(32, 0.75f, true)
    private var owner = ""

    data class Result(
            val changes: List<GroupActivity.Change> = emptyList(),
            val pending: List<GroupActivity.Change> = emptyList(),
            val memberCount: Int = 0
    )

    fun inspect(account: String, room: String, source: GroupActivity.Source,
                pending: List<GroupActivity.Change> = emptyList()): Result {
        if (owner != account) {
            snapshots.clear()
            owner = account
        }
        val previous = snapshots[room]
        if (source.same(previous?.source)) return Result()
        val names = GroupActivity.snapshot(account, source.members, source.data) ?: return Result()
        val changes = GroupActivity.changes(previous?.names, names, account).filter(policy::accepts)
        if (pending.isEmpty() && changes.isNotEmpty()) return Result(pending = changes)
        val (confirmed, unconfirmed) = changes.partition { it in pending }
        if (unconfirmed.isEmpty()) {
            val cached = source.takeIf { it.data.size + it.members.length * 2 <= 48 * 1024 }
            snapshots[room] = Snapshot(names, cached)
        } else {
            val baseline = names.toMutableMap()
            for (change in unconfirmed) baseline[change.member] = change.before
            snapshots[room] = Snapshot(baseline, null)
        }
        if (snapshots.size > 32) snapshots.remove(snapshots.keys.first())
        return Result(confirmed, unconfirmed, names.size)
    }
}

/** 只在群会话有活动时检查，所有查询与差异确认都在后台串行执行。 */
internal class GroupActivityFeature : Feature {
    override val spec = WeChatFeatures.GROUP_ACTIVITY
    @Volatile private var monitor: Monitor? = null
    private lateinit var context: FeatureContext

    override fun install(context: FeatureContext) {
        this.context = context
        ChatFooterBinding.subscribe(context) { monitor?.offer(it, true) }
        MessageInsertObserver.subscribe(context, spec.id) { info ->
            if (info.isSend == 0 && info.type and 65535 in 1..9998) monitor?.offer(info.talker, false)
        }
        context.appContext?.let { app ->
            AiRuntime.bind(context)
            if (context.has("ai_text_scene") && context.has("net_scene_queue")) {
                runCatching { AiTextSender.install(context) }
                        .onFailure { XLog.w("X/GroupActivity", "群聊文字发送接口不可用") }
            }
            context.hooks.onRollback(SelfAccount.observe(app) { onAppearanceChanged(spec.id) })
        }
        context.hooks.onRollback { stop() }
        onConfigChanged(spec.id, context.config.getBoolean(spec.configKey, false))
    }

    @Synchronized
    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        val account = if (enabled) SelfAccount.wxid(context.appContext) else ""
        if (account.isBlank()) return stop()
        val raw = context.config.getString(XSettings.KEY_GROUP_ACTIVITY, "")
        if (monitor?.matches(account, raw) == true) return
        stop()
        val policy = GroupActivityPolicy.read(raw, account)
        if ((policy.rename || policy.leave) && (policy.local.isNotEmpty() || policy.autoSend && policy.send.isNotEmpty())) {
            monitor = Monitor(account, raw, policy)
        }
    }

    override fun onAppearanceChanged(featureId: String) {
        onConfigChanged(featureId, context.config.getBoolean(spec.configKey, false))
    }

    @Synchronized
    private fun stop() {
        val previous = monitor
        monitor = null
        previous?.close()
    }

    private inner class Monitor(private val owner: String, private val settings: String, private val policy: GroupActivityPolicy) {
        fun matches(account: String, raw: String) = account == owner && raw == settings

        private val worker = ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "X-GroupActivity").apply { isDaemon = true }
        }.apply {
            removeOnCancelPolicy = true
            setKeepAliveTime(20, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
        private val api = HostWriteApi(context)
        private val pending = HashMap<String, ScheduledFuture<*>>()
        private val checked = LinkedHashMap<String, Long>()
        private val tracker = GroupActivityTracker(policy)

        @Synchronized
        fun close() {
            worker.shutdownNow()
            pending.clear()
        }

        @Synchronized
        fun offer(room: String?, opened: Boolean) {
            if (room == null || policy.route(room) == null || worker.isShutdown) return
            val queued = pending[room]
            val delay = GroupActivity.checkDelay(opened, queued != null, pending.size, checked[room],
                    SystemClock.elapsedRealtime()) ?: return
            // 合并活跃群的连续消息，打开会话时可提前尚未开始的检查。
            if (queued != null && (queued.getDelay(TimeUnit.MILLISECONDS) <= delay || !queued.cancel(false))) return
            pending[room] = worker.schedule({
                synchronized(this) {
                    checked[room] = SystemClock.elapsedRealtime()
                    if (checked.size > 128) checked.remove(checked.keys.first())
                }
                checkRoom(room)
            }, delay, TimeUnit.MILLISECONDS)
        }

        private fun active() = monitor === this && context.hooks.isActive &&
                FeatureSwitch.on(context.config, spec.configKey, false) &&
                matches(api.editAccount(), context.config.getString(XSettings.KEY_GROUP_ACTIVITY, ""))

        private fun record(ok: Boolean) {
            if (ok) XDiagnostics.hit(context.diagnostics, spec.id) else XDiagnostics.fail(spec.id)
        }

        private fun checkRoom(room: String, confirmation: List<GroupActivity.Change> = emptyList(), retries: Int = 2) {
            var scheduled = false
            try {
                if (!active()) return
                val source = api.groupSnapshot(owner, room) ?: return
                if (!active()) return
                val result = tracker.inspect(owner, room, source, confirmation)
                if (result.pending.isNotEmpty() && retries > 0 && active()) {
                    worker.schedule({ checkRoom(room, result.pending, retries - 1) }, 2500, TimeUnit.MILLISECONDS)
                    scheduled = true
                }
                if (result.changes.isEmpty()) return
                policy.deliver(room, result.changes, result.memberCount, ::active, api::publicNickname,
                        insert = { record(api.insertSystemMessage(room, it, System.currentTimeMillis() / 1000L) > 0) },
                        submit = { text ->
                            val service = AiRuntime.current
                            if (service == null) record(false)
                            else service.sendText(owner, room, text, null, callback = { response ->
                                if (active()) record(response.getOrDefault(false))
                            }, allowed = ::active)
                        })
            } catch (error: Exception) {
                if (active()) {
                    XDiagnostics.fail(spec.id)
                    XLog.w("X/GroupActivity", "群资料检查失败：${XLog.errorType(error)}")
                }
            } finally {
                if (!scheduled) synchronized(this) { pending.remove(room) }
            }
        }
    }
}
