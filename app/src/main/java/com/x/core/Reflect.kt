package com.x.core

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 宿主类的反射访问，类、字段、方法与构造器按签名缓存。 */
object Reflect {

    private val classes = HashMap<Pair<ClassLoader?, String>, Class<*>?>()
    private val fields = HashMap<Pair<Class<*>, String>, Field?>()
    private val methods = HashMap<MethodKey, Method?>()
    private val countedMethods = HashMap<CountedMethodKey, Method?>()
    private val constructors = HashMap<Pair<Class<*>, List<Class<*>?>>, Constructor<*>?>()

    private data class MethodKey(val owner: Class<*>, val name: String, val params: List<Class<*>?>)
    private data class CountedMethodKey(val owner: Class<*>, val name: String, val count: Int)

    /** 按名加载类，失败返回 null。 */
    fun classOf(name: String, loader: ClassLoader?): Class<*>? {
        val key = loader to name
        synchronized(classes) {
            if (classes.containsKey(key)) return classes[key]
            val type = try {
                Class.forName(name, false, loader)
            } catch (_: Throwable) {
                null
            }
            classes[key] = type
            return type
        }
    }

    /** 沿父类链查找字段，含私有字段。 */
    fun field(type: Class<*>?, name: String): Field? {
        if (type == null) return null
        val key = type to name
        synchronized(fields) {
            if (fields.containsKey(key)) return fields[key]
            var current: Class<*>? = type
            var found: Field? = null
            while (current != null && current != Any::class.java) {
                found = try {
                    current.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: Throwable) {
                    null
                }
                if (found != null) break
                current = current.superclass
            }
            fields[key] = found
            return found
        }
    }

    /** 按形状沿父类链查找字段。 */
    fun findField(type: Class<*>?, predicate: (Field) -> Boolean): Field? {
        var current = type
        while (current != null) {
            for (candidate in current.declaredFields) {
                if (predicate(candidate)) {
                    candidate.isAccessible = true
                    return candidate
                }
            }
            current = current.superclass
        }
        return null
    }

    /** 枚举本类与父类的全部字段。 */
    fun allFields(type: Class<*>?): List<Field> {
        val result = ArrayList<Field>()
        var current = type
        while (current != null) {
            result.addAll(current.declaredFields)
            current = current.superclass
        }
        for (candidate in result) candidate.isAccessible = true
        return result
    }

    /** 按名字与参数类型查找方法；`params` 为空表示无参。 */
    fun methodOrNull(type: Class<*>?, name: String, vararg params: Class<*>?): Method? {
        if (type == null) return null
        val key = MethodKey(type, name, params.toList())
        synchronized(methods) {
            if (methods.containsKey(key)) return methods[key]
            val found = try {
                type.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: Throwable) {
                null
            }
            methods[key] = found
            return found
        }
    }

    /** 按名字与参数个数查找方法，忽略参数类型。 */
    fun methodByCount(type: Class<*>?, name: String, paramCount: Int): Method? {
        if (type == null) return null
        val key = CountedMethodKey(type, name, paramCount)
        synchronized(countedMethods) {
            if (countedMethods.containsKey(key)) return countedMethods[key]
            var current: Class<*>? = type
            while (current != null) {
                for (candidate in current.declaredMethods) {
                    if (candidate.name == name && candidate.parameterTypes.size == paramCount) {
                        candidate.isAccessible = true
                        countedMethods[key] = candidate
                        return candidate
                    }
                }
                current = current.superclass
            }
            countedMethods[key] = null
            return null
        }
    }

    /** 按名字与参数类型沿父类链查找方法，子类没声明时向上找。 */
    fun methodUp(type: Class<*>?, name: String, vararg params: Class<*>?): Method? {
        if (type == null) return null
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            val found = methodOrNull(current, name, *params)
            if (found != null) return found
            current = current.superclass
        }
        return null
    }

    /** 枚举本类与父类的全部方法。 */
    fun allMethods(type: Class<*>?): List<Method> {
        val result = ArrayList<Method>()
        var current = type
        while (current != null) {
            result.addAll(current.declaredMethods)
            current = current.superclass
        }
        for (candidate in result) {
            try {
                candidate.isAccessible = true
            } catch (_: Throwable) {
            }
        }
        return result
    }

    /** 按形状筛选方法。 */
    fun matchingMethods(type: Class<*>?, predicate: (Method) -> Boolean): List<Method> =
            allMethods(type).filter(predicate)

    /** 按参数类型查找构造器。 */
    fun ctorOrNull(type: Class<*>?, vararg params: Class<*>?): Constructor<*>? {
        if (type == null) return null
        val key = type to params.toList()
        synchronized(constructors) {
            if (constructors.containsKey(key)) return constructors[key]
            val found = try {
                type.getDeclaredConstructor(*params).apply { isAccessible = true }
            } catch (_: Throwable) {
                null
            }
            constructors[key] = found
            return found
        }
    }

    /** 读字段值。 */
    fun read(instance: Any?, field: Field?): Any? {
        if (instance == null || field == null) return null
        return try {
            field.get(instance)
        } catch (_: Throwable) {
            null
        }
    }

    /** 读静态字段；非静态字段取不到值，返回 null。 */
    fun readStatic(field: Field?): Any? {
        if (field == null) return null
        return try {
            field.get(null)
        } catch (_: Throwable) {
            null
        }
    }

    /** 写字段值。 */
    fun write(instance: Any?, field: Field?, value: Any?): Boolean {
        if (instance == null || field == null) return false
        return try {
            field.set(instance, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** 调用方法。 */
    fun invoke(target: Any?, method: Method?, vararg args: Any?): Any? {
        if (method == null) return null
        return try {
            method.isAccessible = true
            method.invoke(target, *args)
        } catch (_: Throwable) {
            null
        }
    }

    /** 不执行构造器直接分配实例，宿主构造参数不可控时用。 */
    fun allocate(type: Class<*>?): Any? {
        if (type == null) return null
        return try {
            val unsafeClass = Class.forName("sun.misc.Unsafe", false, type.classLoader)
            val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
            val unsafe = field.get(null)
            unsafeClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, type)
        } catch (_: Throwable) {
            null
        }
    }

    /** 取整数。 */
    fun intOf(value: Any?): Int? = when (value) {
        is Int -> value
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }

    /** 取长整数。 */
    fun longOf(value: Any?): Long? = when (value) {
        is Long -> value
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }

    /** 是否静态方法。 */
    fun isStatic(method: Method): Boolean = Modifier.isStatic(method.modifiers)

    /** 是否布尔返回。 */
    fun isBoolean(method: Method): Boolean =
            method.returnType == Boolean::class.javaPrimitiveType ||
                    method.returnType == Boolean::class.javaObjectType

    /** 是否 void 返回。 */
    fun isVoid(method: Method): Boolean = method.returnType.name == "void"

    /** 是否字符串返回。 */
    fun isString(method: Method): Boolean = method.returnType == String::class.java

}
