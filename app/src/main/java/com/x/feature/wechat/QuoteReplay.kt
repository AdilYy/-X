package com.x.feature.wechat

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Pair
import com.x.adapt.wechat.WeChatSymbols
import com.x.core.Reflect
import com.x.core.XLog
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier

private const val TAG = "X/QuoteRepeat"
private const val QUOTE_MAX_PARAMS = 24
private const val PAIR = "android.util.Pair"

/** 引用消息复读：直接调宿主应用消息发送入口，保留 XML 里的 refermsg。 */
object QuoteReplay {

    private val main = Handler(Looper.getMainLooper())

    /** 在后台线程重发引用消息。 */
    fun repeat(context: Context?, talker: String?, xml: String?): Boolean {
        if (context == null || talker.isNullOrEmpty() || xml.isNullOrEmpty()) {
            toast(context, "引用内容不可用")
            return false
        }
        val appContext = context.applicationContext ?: context
        val worker = Thread({ send(appContext, talker, xml) }, "X-QuoteRepeat")
        worker.isDaemon = true
        worker.start()
        return true
    }

    private fun send(context: Context, talker: String, xml: String) {
        try {
            val send = sender(context.classLoader)
                    ?: throw IllegalStateException("未找到引用发送方法")
            val types = send.parameterTypes
            if (types.size <= 6
                    || types[3] != String::class.java
                    || types[6] != String::class.java) {
                throw IllegalStateException("引用发送签名位置变了: " + describe(types))
            }
            val appMsg = parse(types[0], xml)
                    ?: throw IllegalStateException("引用 XML 解析失败")
            val args = arguments(send, appMsg, talker, "X_quote_" + System.currentTimeMillis())
            val result = send.invoke(null, *args)
            if (result !is Pair<*, *>) {
                throw IllegalStateException("微信未返回引用发送结果")
            }
            val code = (result.first as? Number)?.toInt() ?: -1
            XLog.i(TAG, "引用复读返回：返回码 $code，本地消息号 ${result.second}，会话 $talker")
            if (code != 0) throw IllegalStateException("微信发送返回 code=$code")
        } catch (throwable: Throwable) {
            XLog.e(TAG, "引用复读失败", throwable)
            toast(context, "引用复读失败：" + UiSupport.rootMessage(throwable))
        }
    }

    /** 按发送方法签名填充参数：会话地址、消息编号与引用对象，供卡片发送复用。 */
    internal fun arguments(send: java.lang.reflect.Method, appMsg: Any, talker: String, msgId: String): Array<Any?> {
        val types = send.parameterTypes
        val talkerIndex = types.indexOfFirst { it.simpleName.endsWith("MsgIdTalker") }
        if (talkerIndex < 0) throw IllegalStateException("发送签名内没有 MsgIdTalker")
        val reference = msgIdTalker(types[talkerIndex], talker)
                ?: throw IllegalStateException("MsgIdTalker 构造失败")
        val args = arrayOfNulls<Any?>(types.size)
        args[0] = appMsg
        for (index in 1 until types.size) {
            val type = types[index]
            args[index] = when {
                type.simpleName.endsWith("MsgIdTalker") -> reference
                type == ByteArray::class.java -> null
                type == java.lang.Boolean.TYPE -> false
                index == 3 -> talker
                index == 6 -> msgId
                else -> ""
            }
        }
        return args
    }

    /** 按形状找静态发送入口：返回 Pair、第二个参数是 String、第六个是字节数组、带 MsgIdTalker。 */
    internal fun sender(loader: ClassLoader): java.lang.reflect.Method? {
        val owner = Reflect.classOf(WeChatSymbols.QUOTE_SENDER, loader)
        if (owner == null) {
            XLog.w(TAG, "引用发送类未加载：${WeChatSymbols.QUOTE_SENDER}")
            return null
        }
        val candidates = Reflect.matchingMethods(owner) { method ->
            Reflect.isStatic(method) &&
                    method.returnType.name == PAIR &&
                    method.parameterCount > 5 &&
                    method.parameterCount <= QUOTE_MAX_PARAMS &&
                    method.parameterTypes[1] == String::class.java &&
                    method.parameterTypes[5] == ByteArray::class.java &&
                    method.parameterTypes.any { it.simpleName.endsWith("MsgIdTalker") }
        }
        val best = candidates.maxByOrNull { it.parameterCount }
        if (best == null) {
            XLog.w(TAG, "引用发送形状未命中，候选：" + describeOwner(owner))
            return null
        }
        XLog.i(TAG, "引用发送入口：${best.name}(${best.parameterCount} 参)")
        return best
    }

    /** 找「String → 应用消息」的静态解析入口。 */
    internal fun parse(appMsgClass: Class<*>, xml: String): Any? {
        val candidates = appMsgClass.declaredMethods.filter {
            Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == String::class.java &&
                    it.returnType == appMsgClass
        }
        val parse = candidates.firstOrNull { it.name == "v" } ?: candidates.firstOrNull()
        if (parse == null) {
            XLog.w(TAG, "引用 XML 解析方法未命中：${appMsgClass.name}")
            return null
        }
        parse.isAccessible = true
        return parse.invoke(null, xml)
    }

    /** 找 `MsgIdTalker(long, String)` 构造器。 */
    internal fun msgIdTalker(clazz: Class<*>, talker: String): Any? {
        val ctor: Constructor<*>? = clazz.declaredConstructors.firstOrNull {
            val types = it.parameterTypes
            types.size == 2 && types[0] == java.lang.Long.TYPE && types[1] == String::class.java
        }
        if (ctor == null) {
            XLog.w(TAG, "MsgIdTalker 构造器未命中：${clazz.name}")
            return null
        }
        ctor.isAccessible = true
        return ctor.newInstance(0L, talker)
    }

    private fun describe(types: Array<Class<*>>): String = types.joinToString(", ") { it.simpleName }

    private fun describeOwner(owner: Class<*>): String {
        val builder = StringBuilder(owner.simpleName).append(':')
        for (method in owner.declaredMethods) {
            if (method.parameterCount < 6) continue
            builder.append("\n  ").append(method.name)
                    .append('(').append(method.parameterCount).append(" 参)")
                    .append(": ").append(describe(method.parameterTypes))
                    .append(" -> ").append(method.returnType.simpleName)
        }
        return builder.toString()
    }

    private fun toast(context: Context?, text: String) {
        if (context == null) return
        main.post { UiSupport.toast(context, text) }
    }
}
