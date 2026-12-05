package com.x.feature.wechat

import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.FeatureContext
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap

/** 消息底层入库后的共享通知。 */
internal object MessageInsertObserver {
    private val observers = ConcurrentHashMap<String, (ChatBinding.MessageInfo) -> Unit>()

    fun subscribe(context: FeatureContext, id: String, observer: (ChatBinding.MessageInfo) -> Unit) {
        context.hooks.shared("wechat.message_insert") { hooks ->
            val insert = requireNotNull(context.target("ai_message_insert"))
            val entity = requireNotNull(context.target("message_identity")).returnType
            check(insert.parameterTypes.contentEquals(arrayOf(entity, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE)) &&
                    insert.returnType == java.lang.Long.TYPE && !java.lang.reflect.Modifier.isStatic(insert.modifiers)) {
                "消息入库接口签名不匹配"
            }
            val binding = ChatBinding().apply { resolveMessageClass(context) }
            hooks.hook(insert, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                val inserted = (result as? Number)?.toLong() ?: 0L
                if (inserted > 0) {
                    val info = runCatching { binding.read(chain.getArgs().firstOrNull()) }.getOrNull()
                    if (info != null) observers.forEach { (feature, action) ->
                        try { action(if (info.msgId > 0) info else info.copy(msgId = inserted)) }
                        catch (error: Exception) {
                            XDiagnostics.fail(feature)
                            XLog.w("X/MessageInsert", "消息通知失败：${XLog.errorType(error)}")
                        }
                    }
                }
                result
            }, "x.message_insert.observer")
        }
        observers[id] = observer
        context.hooks.onRollback { observers.remove(id, observer) }
    }
}
