package com.x.feature.wechat

import com.x.core.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** 宿主响应协议对象的独立解析与替换。 */
internal object HostProtoAccess {
    private val fields = ConcurrentHashMap<Class<*>, List<Field>>()

    private fun fieldsOf(type: Class<*>): List<Field> = fields.getOrPut(type) {
        Reflect.allFields(type).filter {
            !Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers) && !it.type.isPrimitive
        }
    }

    fun editResponse(request: Any, transform: (ByteArray) -> ByteArray?): Boolean {
        val rawGetter = Reflect.methodUp(request.javaClass, "getWXPRespData")
        if (rawGetter != null) {
            val bytes = rawGetter.invoke(request) as? ByteArray ?: return false
            val changed = transform(bytes) ?: return false
            val setter = checkNotNull(Reflect.methodUp(request.javaClass, "setWXPRespData", ByteArray::class.java))
            setter.invoke(request, changed)
            return true
        }
        val getter = checkNotNull(Reflect.methodUp(request.javaClass, "getRespObj")) { "响应包装入口缺失" }
        val wrapper = checkNotNull(getter.invoke(request)) { "响应包装为空" }
        val candidates = fieldsOf(wrapper.javaClass).groupBy { it.declaringClass }.values
                .asSequence().map { declared -> declared.mapNotNull { field ->
                    val current = field.get(wrapper) ?: return@mapNotNull null
                    val serialize = Reflect.methodUp(current.javaClass, "toByteArray")
                            ?.takeIf { it.returnType == ByteArray::class.java } ?: return@mapNotNull null
                    Triple(field, current, serialize)
                } }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val (field, current, serialize) = checkNotNull(candidates.singleOrNull()) { "响应协议字段不唯一或缺失" }
        val bytes = serialize.invoke(current) as? ByteArray ?: return false
        val changed = transform(bytes) ?: return false
        val parse = checkNotNull(Reflect.methodUp(current.javaClass, "parseFrom", ByteArray::class.java)) {
            "协议解析入口缺失"
        }
        val receiver = if (Modifier.isStatic(parse.modifiers)) null
            else current.javaClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val parsed = parse.invoke(receiver, changed) ?: receiver
        check(parsed != null && field.type.isInstance(parsed)) { "协议解析结果类型不符" }
        field.set(wrapper, parsed)
        return true
    }

    fun cleanTransfer(result: Any) {
        val carriers = fieldsOf(result.javaClass).mapNotNull { field ->
            val value = field.get(result) ?: return@mapNotNull null
            if (value.javaClass.name.startsWith("java.") || value.javaClass.isArray) null else value
        }
        check(carriers.size == 1) { "广告传输协议字段不唯一或缺失" }
        val carrier = carriers.single()
        val edits = fieldsOf(carrier.javaClass).filter { it.type == String::class.java }.mapNotNull { field ->
            val text = field.get(carrier) as? String ?: return@mapNotNull null
            val edit = AdPayloadCleaner.response(text, slotOnly = true) ?: return@mapNotNull null
            if (edit.changed == 0) null else Triple(field, text, edit)
        }
        val applied = ArrayList<Pair<Field, String>>()
        try {
            for ((field, original, edit) in edits) {
                field.set(carrier, edit.text)
                applied.add(field to original)
            }
        } catch (error: Exception) {
            applied.asReversed().forEach { (field, original) -> runCatching { field.set(carrier, original) } }
            throw error
        }
    }
}
