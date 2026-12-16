package com.x.feature.wechat

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.ReplacementSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.core.XLog
import com.x.core.Reflect
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlinx.coroutines.*
import kotlin.coroutines.CoroutineContext

internal enum class RoomBadge(val title: String, val color: Int) {
    OWNER("群主", 0xffc28a14.toInt()), ADMIN("管理员", 0xff377ad2.toInt()), MEMBER("群员", 0xff858990.toInt())
}

internal class RoomRoles(val owner: String, val members: Map<String, RoomBadge>, val names: Map<String, String>) {
    companion object {
        fun parse(owner: String, bytes: ByteArray): RoomRoles {
            val reader = ProtoReader(bytes)
            val roles = mutableMapOf<String, RoomBadge>()
            val names = mutableMapOf<String, String>()
            for (field in reader.fields()) {
                if (field.number != 1 || field.wire != 2) continue
                val data = reader.fields(field)
                fun text(n: Int) = data.lastOrNull { it.number == n && it.wire == 2 }?.let(reader::string).orEmpty()
                val id = text(1)
                if (id.isBlank()) continue
                names[id] = text(2)
                val flag = data.lastOrNull { it.number == 3 && it.wire == 0 }?.let(reader::number) ?: 0L
                roles[id] = when {
                    id == owner -> RoomBadge.OWNER
                    flag and 0x800L != 0L -> RoomBadge.ADMIN
                    else -> RoomBadge.MEMBER
                }
            }
            if (owner.isNotBlank()) roles[owner] = RoomBadge.OWNER
            return RoomRoles(owner, roles, names)
        }

        private val list = Regex("<atuserlist>(.*?)</atuserlist>", RegexOption.DOT_MATCHES_ALL)
        private val mention = Regex("@[^@\n\u2005]+(?=\u2005|$)")
        fun highlights(text: String, source: String, self: String, owner: String): List<Pair<IntRange, Int>> {
            val ids = list.find(source)?.groupValues?.get(1)?.trim()?.removeSurrounding("<![CDATA[", "]]>")
                    ?.split(',')?.map { it.trim() } ?: return emptyList()
            val matches = mention.findAll(text).toList()
            if (matches.any { it.range.last == text.lastIndex && it.value.any(Char::isWhitespace) }) return emptyList()
            if (ids.size != matches.size || text.count { it == '@' } != ids.size) return emptyList()
            return matches.mapIndexedNotNull { index, match ->
                val id = ids[index]
                when {
                    id.isBlank() -> null
                    id == self -> match.range to 0xffef4646.toInt()
                    id == owner -> match.range to RoomBadge.OWNER.color
                    else -> null
                }
            }
        }
    }
}

private object RoomCache {
    private val entries = android.util.LruCache<Pair<String, String>, Pair<Long, RoomRoles>>(12)
    @Synchronized
    fun read(api: HostWriteApi, account: String, room: String): RoomRoles? {
        val key = account to room
        val now = SystemClock.elapsedRealtime()
        entries.get(key)?.let { if (now - it.first < 60000) return it.second }
        return api.roomRoles(room)?.also {
            if (it.members.isNotEmpty() && it.owner.isNotEmpty()) entries.put(key, now to it)
        }
    }
}

private class BadgeSpan(val badge: RoomBadge) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?) =
            (paint.measureText(badge.title) * .84f + paint.textSize).toInt()

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int,
                      y: Int, bottom: Int, paint: Paint) {
        val p = Paint(paint)
        val unit = paint.textSize
        val width = getSize(paint, text, start, end, null) - unit * .35f
        p.color = badge.color
        canvas.drawRoundRect(x, y - unit * .92f, x + width, y + unit * .2f, unit * .22f, unit * .22f, p)
        p.color = android.graphics.Color.WHITE
        p.textSize = unit * .84f
        canvas.drawText(badge.title, x + unit * .32f, y - unit * .04f, p)
    }
}

private class MentionSpan(color: Int) : ForegroundColorSpan(color)

internal class RoomDecoration(private val mentions: Boolean) : Feature {
    override val spec = if (mentions) WeChatFeatures.ROOM_MENTIONS else WeChatFeatures.ROOM_BADGES
    private var reported = false
    private val decorated = WeakHashMap<View, WeakReference<View>>()
    private val jobs = WeakHashMap<View, Job>()

    override fun install(context: FeatureContext) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val scope = CoroutineScope(SupervisorJob() + object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { main.post(block) }
        })
        context.hooks.onRollback { scope.cancel() }
        val api = HostWriteApi(context)
        fun enabled() = context.hooks.isActive && FeatureSwitch.on(context.config, spec.configKey, false)
        ChatMenuHost.onRow(context) { row, _, holder ->
            row ?: return@onRow
            jobs.remove(row)?.cancel()
            decorated.remove(row)?.get()?.let(::restore)
            if (!enabled()) return@onRow
            val binding = ChatMenuHost.binding
            val info = binding.read(binding.boundMessage(row)) ?: return@onRow
            val room = info.talker ?: return@onRow
            if (!ProfilePageLogic.isRoom(room)) return@onRow
            val content = info.content.orEmpty()
            val sender = MessageXml.groupPrefix(content, info.isSend)?.substringBefore(':').orEmpty()
            val body = MessageXml.bodyOf(content, info.isSend)
            if (mentions && (info.type != 1 || '@' !in body)) return@onRow
            if (!mentions && (info.isSend != 0 || sender.isBlank())) return@onRow
            val nick = if (mentions || holder == null) null else listOf("userTV", "brc").firstNotNullOfOrNull {
                Reflect.read(holder, Reflect.field(holder.javaClass, it)) as? TextView
            }
            jobs[row] = scope.launch {
                try {
                    val account = api.editAccount()
                    if (account.isBlank()) return@launch
                    val (roles, name) = withContext(Dispatchers.IO) {
                        val data = RoomCache.read(api, account, room) ?: return@withContext null
                        data to if (nick == null && !mentions) api.contactName(sender, room) else ""
                    } ?: return@launch
                    if (!enabled() || account != api.editAccount() || binding.boundMessage(row) !== info.raw) return@launch
                    val target = if (mentions) {
                        val msg = info.raw
                        val source = (Reflect.invoke(msg, Reflect.methodUp(msg.javaClass, "getMsgSource"))
                                ?: Reflect.read(msg, Reflect.field(msg.javaClass, "field_msgSource"))
                                ?: Reflect.read(msg, Reflect.field(msg.javaClass, "msgSource"))) as? String ?: return@launch
                        val ranges = RoomRoles.highlights(body, source, account, roles.owner)
                        if (ranges.isEmpty()) return@launch
                        val view = find(row) { it == body } ?: return@launch
                        val value = SpannableStringBuilder(read(view))
                        for ((range, color) in ranges) value.setSpan(MentionSpan(color), range.first, range.last + 1,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        write(view, value)
                        view
                    } else {
                        val badge = roles.members[sender] ?: return@launch
                        val view = nick ?: find(row) { it.isNotBlank() && it != body &&
                                (it == name || it == roles.names[sender]) } as? TextView ?: return@launch
                        if (view.text.isNullOrBlank() || view.visibility != View.VISIBLE) return@launch
                        val value = SpannableStringBuilder("\uFFFC").append(view.text)
                        value.setSpan(BadgeSpan(badge), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        view.text = value
                        view
                    }
                    decorated[row] = WeakReference(target)
                    XDiagnostics.hit(context.diagnostics, spec.id)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Throwable) {
                    if (!reported) XLog.w("X/Room", "群聊显示暂不可用：${XLog.errorType(error)}")
                    reported = true
                }
            }
        }
        ChatMenuHost.install(context)
    }

    private fun read(view: View): CharSequence? = when {
        view is TextView -> view.text
        view.javaClass.name.contains("Neat") -> Reflect.invoke(view, Reflect.methodUp(view.javaClass, "getText")) as? CharSequence
        else -> null
    }

    private fun write(view: View, value: CharSequence) {
        if (view is TextView) view.text = value
        else requireNotNull(Reflect.methodUp(view.javaClass, "setText", CharSequence::class.java)).invoke(view, value)
    }

    private fun find(view: View, accept: (String) -> Boolean): View? {
        if (view.visibility != View.VISIBLE) return null
        if (read(view)?.toString()?.let(accept) == true) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), accept)?.let { return it }
        return null
    }

    private fun restore(view: View) {
        val text = read(view) as? Spanned ?: return
        val marks = text.getSpans(0, text.length, Any::class.java).filter { it is BadgeSpan || it is MentionSpan }
        if (marks.isEmpty()) return
        val value = SpannableStringBuilder(text)
        for (mark in marks) {
            value.removeSpan(mark)
            if (mark is BadgeSpan && value.startsWith("\uFFFC")) value.delete(0, 1)
        }
        write(view, value)
    }

    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (featureId != spec.id || enabled) return
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        for (target in decorated.values.toList()) {
            try {
                target.get()?.let(::restore)
            } catch (error: Throwable) {
                XLog.w("X/Room", "恢复群聊显示失败：${XLog.errorType(error)}")
            }
        }
        decorated.clear()
    }
}
