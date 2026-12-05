package com.x.core

import java.lang.reflect.Method

/**
 * 方法描述符：`Lcom/x/y;->a(Landroid/content/Context;)Z`。
 *
 * 用来把运行期解析到的方法写进配置，下次宿主启动、还没有 Context 的时候再反射取回来，
 * 这样早期钩子不必依赖锚点解析就能先挂上。
 */
object MethodDescriptor {

    /** 生成方法描述符。 */
    fun of(method: Method): String {
        val builder = StringBuilder("L")
        builder.append(method.declaringClass.name.replace('.', '/')).append(";->")
        builder.append(method.name).append('(')
        for (type in method.parameterTypes) builder.append(typeName(type))
        builder.append(')').append(typeName(method.returnType))
        return builder.toString()
    }

    /** 按描述符取回方法，形状不对或类不存在时返回 null。 */
    fun resolve(descriptor: String, loader: ClassLoader): Method? {
        if (!descriptor.startsWith("L")) return null
        val arrow = descriptor.indexOf("->")
        val open = descriptor.indexOf('(', arrow)
        val close = descriptor.indexOf(')', open)
        if (arrow <= 1 || open < 0 || close < 0) return null
        var rawName = descriptor.substring(1, arrow)
        if (rawName.endsWith(";")) rawName = rawName.dropLast(1)
        val className = rawName.replace('/', '.')
        val methodName = descriptor.substring(arrow + 2, open)
        return try {
            val body = descriptor.substring(open + 1, close)
            val params = ArrayList<Class<*>>()
            var index = 0
            while (index < body.length) {
                val end = typeEnd(body, index)
                if (end <= index) return null
                params.add(typeOf(body.substring(index, end), loader))
                index = end
            }
            val clazz = Class.forName(className, false, loader)
            clazz.getDeclaredMethod(methodName, *params.toTypedArray()).takeIf { of(it) == descriptor }?.apply {
                isAccessible = true
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** 日志用的可读签名：`类名#方法名(参数个数)返回类型`。 */
    fun describe(method: Method): String =
            method.declaringClass.name + "#" + method.name +
                    "(" + method.parameterTypes.size + ")" + method.returnType.name

    /** 日志用的可读签名：参数展开成简单类名。 */
    fun signature(method: Method): String =
            method.declaringClass.name + "#" + method.name +
                    "(" + method.parameterTypes.joinToString(",") { it.simpleName } + ")"

    private fun typeEnd(body: String, start: Int): Int {
        val first = body[start]
        if (first == '[') {
            var index = start
            while (index < body.length && body[index] == '[') index++
            return if (index < body.length) typeEnd(body, index) else -1
        }
        if (first == 'L') {
            val semicolon = body.indexOf(';', start)
            return if (semicolon < 0) -1 else semicolon + 1
        }
        return start + 1
    }

    private fun typeOf(name: String, loader: ClassLoader): Class<*> = when (name[0]) {
        'Z' -> java.lang.Boolean.TYPE
        'B' -> java.lang.Byte.TYPE
        'C' -> java.lang.Character.TYPE
        'S' -> java.lang.Short.TYPE
        'I' -> java.lang.Integer.TYPE
        'J' -> java.lang.Long.TYPE
        'F' -> java.lang.Float.TYPE
        'D' -> java.lang.Double.TYPE
        'V' -> java.lang.Void.TYPE
        'L' -> Class.forName(
                name.substring(1, name.length - 1).replace('/', '.'),
                false,
                loader
        )
        else -> Class.forName(name.replace('/', '.'), false, loader)
    }

    private fun typeName(type: Class<*>): String = when {
        type == java.lang.Boolean.TYPE -> "Z"
        type == java.lang.Byte.TYPE -> "B"
        type == java.lang.Character.TYPE -> "C"
        type == java.lang.Short.TYPE -> "S"
        type == java.lang.Integer.TYPE -> "I"
        type == java.lang.Long.TYPE -> "J"
        type == java.lang.Float.TYPE -> "F"
        type == java.lang.Double.TYPE -> "D"
        type == java.lang.Void.TYPE -> "V"
        type.isArray -> "[" + typeName(type.componentType!!)
        else -> "L" + type.name.replace('.', '/') + ";"
    }
}
