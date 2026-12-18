package com.x.feature.wechat

import com.x.feature.FeatureContext

/** 微信文字消息的最小发送通道，供智能对话和群成员动态提醒共用。 */
internal object TextMessageSender {
    @Volatile
    private var constructor: java.lang.reflect.Constructor<*>? = null

    fun install(context: FeatureContext) {
        context.hooks.shared("wechat.text_sender") { hooks ->
            val scene = requireNotNull(context.targetClass("ai_text_scene"))
            constructor = scene.getDeclaredConstructor(
                    String::class.java,
                    String::class.java,
                    Integer.TYPE,
                    Integer.TYPE,
                    java.lang.Long.TYPE,
                    String::class.java
            ).apply { isAccessible = true }
            hooks.onRollback { constructor = null }
            check(WeChatNetQueue.install(context.withHooks(hooks))) { "微信网络队列未就绪" }
        }
    }

    fun available(): Boolean = constructor != null && WeChatNetQueue.ready()

    fun send(talker: String, text: String, allowed: () -> Boolean = { true }): Boolean {
        if (talker.isBlank() || text.isBlank() || text.length > 20_000 || !allowed()) return false
        return runCatching {
            VoiceHostSend.onHost {
                if (!allowed() || !WeChatNetQueue.ready()) return@onHost false
                val scene = constructor?.newInstance(talker, text, 1, 0, 0L, null) ?: return@onHost false
                WeChatNetQueue.send(scene)
            }
        }.getOrDefault(false)
    }
}
