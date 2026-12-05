package com.x.feature.wechat

import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 已条件写入消息的宿主变更通知。 */
internal class HostMessageNotification private constructor(
        private val notify: Method,
        private val event: Constructor<*>,
        private val invalidate: Method
) {
    fun send(storage: Any, talker: String, message: Any) {
        val change = event.newInstance(talker, "update", message, 0)
        invalidate.invoke(storage)
        notify.invoke(storage, change)
    }

    companion object {
        fun resolve(storage: Any, messageType: Class<*>, method: Method?): HostMessageNotification? {
            if (method == null || !method.declaringClass.isInstance(storage) ||
                    Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE ||
                    method.parameterTypes.size != 1) return null
            val constructor = method.parameterTypes[0].declaredConstructors.singleOrNull {
                it.parameterTypes.contentEquals(arrayOf(String::class.java, String::class.java,
                        messageType, Int::class.javaPrimitiveType))
            } ?: return null
            val invalidate = runCatching { storage.javaClass.getMethod("doNotify") }.getOrNull()
                    ?.takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) } ?: return null
            method.isAccessible = true
            constructor.isAccessible = true
            invalidate.isAccessible = true
            return HostMessageNotification(method, constructor, invalidate)
        }
    }
}
