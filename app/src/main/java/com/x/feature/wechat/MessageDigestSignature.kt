package com.x.feature.wechat

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 消息摘要入口的消息与输出指针契约。 */
internal object MessageDigestSignature {
    fun matches(method: Method, messageType: Class<*>?): Boolean {
        val params = method.parameterTypes
        return messageType != null && !Modifier.isAbstract(method.modifiers) &&
                !method.isBridge && !method.isSynthetic && method.returnType == String::class.java &&
                params.size == 5 && params[0] == messageType &&
                params[1].name == "com.tencent.mm.pointers.PString" && params[1] == params[2] &&
                params[3].name == "com.tencent.mm.pointers.PInt" && params[4] == Boolean::class.javaPrimitiveType
    }
}
