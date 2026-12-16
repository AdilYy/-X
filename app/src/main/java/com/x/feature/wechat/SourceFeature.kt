package com.x.feature.wechat

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.x.config.XSettings
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.WeakHashMap

internal data class SourceLabel(val id: String, val name: String) {
    val encoded get() = "$id|$name"
    fun xml(text: String): String {
        val body = MessageXml.escapeXml(text)
        val label = MessageXml.escapeXml(name)
        return """<msg><appmsg appid="$id" sdkver="0"><title>$body</title><des></des><action>view</action><type>1</type><content>$body</content><url></url><sourcedisplayname>$label</sourcedisplayname></appmsg><appinfo><appname>$label</appname></appinfo></msg>"""
    }

    companion object {
        val presets = listOf(
                SourceLabel("wxe6f1e2780ae2a481", "仅限长比我丑的人可见"),
                SourceLabel("wx00020f3788b9b216", "可爱有文化"),
                SourceLabel("wx00027cf1e9af5065", "诸葛亮你饶了我吧"),
                SourceLabel("wx000833167c8148c4", "秋归"),
                SourceLabel("wx000919db96cd9ab9", "胡麻了耶"),
                SourceLabel("wx00200b5eac1ca02e", "三缺一娱乐空间")
        )
        private val appId = Regex("w[xw][0-9a-fA-F]{16}")
        fun parse(value: String): SourceLabel? {
            val id = value.substringBefore('|').trim()
            val name = value.substringAfter('|', "").trim()
            if (!appId.matches(id) || name.length !in 1..64 || name.any { it.isISOControl() }) return null
            return SourceLabel(id, name)
        }

        fun plain(text: String) = text.isNotBlank() && text.length <= 2048 && '@' !in text &&
                text.none { it.isISOControl() && it !in "\n\r\t" }
    }
}

internal class SourceFeature(private val moments: Boolean) : Feature {
    override val spec = if (moments) WeChatFeatures.MOMENTS_SOURCE else WeChatFeatures.CHAT_SOURCE

    private fun setting(context: FeatureContext): SourceLabel? {
        if (!FeatureSwitch.on(context.config, spec.configKey, false)) return null
        return SourceLabel.parse(context.config.getString(XSettings.KEY_SOURCE_LABEL, ""))
    }

    override fun install(context: FeatureContext) {
        if (moments) installMoments(context) else installChat(context)
    }

    private fun installMoments(context: FeatureContext) {
        val commit = requireNotNull(context.target("source_commit"))
        val id = requireNotNull(context.target("source_sdk_id"))
        val name = requireNotNull(context.target("source_sdk_name"))
        require(listOf(id, name).all { it.declaringClass == commit.declaringClass &&
                it.returnType == commit.declaringClass && !Reflect.isStatic(it) })
        context.hooks.hook(commit, XposedInterface.Hooker { chain ->
            val value = setting(context)
            if (value != null) runCatching {
                id.invoke(chain.getThisObject(), value.id)
                name.invoke(chain.getThisObject(), value.name)
                XDiagnostics.hit(context.diagnostics, spec.id)
            }.onFailure { XLog.w("X/Source", "朋友圈来源设置失败：${XLog.errorType(it)}") }
            chain.proceed()
        }, "x.source.moments")
    }

    private fun installChat(context: FeatureContext) {
        val sender = AppTextSender(requireNotNull(context.target("source_app_send")))
        val bind = requireNotNull(context.target("ai_chat_talker"))
        val click = requireNotNull(context.target("source_send_click"))
        val footerType = bind.declaringClass
        require(ViewGroup::class.java.isAssignableFrom(footerType))
        val quote = requireNotNull(Reflect.methodUp(footerType, "setMsgQuoteRlVisibility", Integer.TYPE))
        ChatFooterBinding.install(context)
        val quoting = WeakHashMap<View, Boolean>()
        context.hooks.hook(quote, XposedInterface.Hooker { chain ->
            val result = chain.proceed()
            val footer = chain.getThisObject() as? View
            if (footer != null) quoting[footer] = chain.getArgs().firstOrNull() == View.VISIBLE
            result
        }, "x.source.quote")
        context.hooks.hook(click, XposedInterface.Hooker { chain ->
            val value = setting(context)
            val button = chain.getArgs().firstOrNull() as? View
            val footer = generateSequence(button) { it.parent as? View }.firstOrNull { footerType.isInstance(it) }
            val room = ChatFooterBinding.room(footer).orEmpty()
            if (value == null || footer !is ViewGroup || quoting[footer] == true ||
                    !footer.isShown || !footer.hasWindowFocus() || room.isBlank()) return@Hooker chain.proceed()
            val input = inputOf(footer) ?: return@Hooker chain.proceed()
            val text = input.text.toString()
            if (!SourceLabel.plain(text) || input.text.getSpans(0, text.length,
                            android.text.style.ReplacementSpan::class.java).isNotEmpty()) return@Hooker chain.proceed()

            // 调用发送入口后不再回落到原生发送，避免结果不明时重复发送。
            val args = runCatching { sender.prepare(room, text, value) }.getOrNull()
            if (args == null) {
                UiSupport.toast(input.context, "标签消息无法构建，已保留原文")
            } else if (runCatching { sender.send(args) }.getOrDefault(false)) {
                if (ChatFooterBinding.room(footer) == room && input.text.toString() == text) input.text.clear()
                XDiagnostics.hit(context.diagnostics, spec.id)
            } else {
                UiSupport.toast(input.context, "未确认发送结果，已保留原文，请先检查会话")
            }
            null
        }, "x.source.click")
    }

    private fun inputOf(view: View): EditText? {
        if (!view.isShown) return null
        if (view is EditText) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) inputOf(view.getChildAt(i))?.let { return it }
        return null
    }
}

internal class AppTextSender(private val method: Method) {
    private val types = method.parameterTypes
    private val parse: Method

    init {
        require(Reflect.isStatic(method) && types.size in listOf(10, 12))
        require(listOf(1, 2, 3, 4, 6, 7, 8).all { types[it] == String::class.java } &&
                types[5] == ByteArray::class.java)
        if (types.size == 10) require(types[9] == java.lang.Long.TYPE)
        else require(types[10] == java.lang.Boolean.TYPE && types[11] == String::class.java &&
                Reflect.ctorOrNull(types[9], java.lang.Long.TYPE, String::class.java) != null)
        parse = types[0].declaredMethods.single {
            Reflect.isStatic(it) && it.returnType == types[0] && it.parameterTypes.contentEquals(arrayOf(String::class.java))
        }.apply { isAccessible = true }
    }

    fun prepare(room: String, text: String, value: SourceLabel): Array<Any?> {
        val args = arrayOfNulls<Any>(types.size)
        args[0] = requireNotNull(parse.invoke(null, value.xml(text)))
        args[1] = value.id
        args[2] = value.name
        args[3] = room
        args[4] = ""
        args[6] = "X_" + java.util.UUID.randomUUID()
        args[7] = ""
        args[8] = ""
        if (types.size == 10) args[9] = 0L
        else {
            args[9] = requireNotNull(Reflect.ctorOrNull(types[9], java.lang.Long.TYPE, String::class.java)).newInstance(0L, room)
            args[10] = false
            args[11] = ""
        }
        return args
    }

    fun send(args: Array<Any?>): Boolean {
        val result = method.invoke(null, *args) as? android.util.Pair<*, *> ?: return false
        return (result.first as? Number)?.toInt() == 0 && ((result.second as? Number)?.toLong() ?: 0L) >= 0
    }
}
