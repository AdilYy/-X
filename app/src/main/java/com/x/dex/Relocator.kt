package com.x.dex

import java.lang.reflect.Method
import kotlin.math.abs

/** 签名失配时的运行时重定位选址规则。 */
object Relocator {

    /** 选址结果。 */
    data class Result(val method: Method?, val matched: Int, val ambiguous: Boolean)

    /** 挑选同名同返回类型的替代方法。 */
    fun pick(owner: Class<*>, name: String, returnTypeName: String, paramCount: Int): Result {
        var best: Method? = null
        var bestDistance = Int.MAX_VALUE
        var ambiguous = false
        var matched = 0
        for (candidate in owner.declaredMethods) {
            if (candidate.isSynthetic || candidate.isBridge) continue
            if (candidate.name != name ||
                    javaTypeName(candidate.returnType) != returnTypeName) {
                continue
            }
            matched++
            val distance = abs(candidate.parameterTypes.size - paramCount)
            when {
                distance < bestDistance -> {
                    best = candidate
                    bestDistance = distance
                    ambiguous = false
                }

                distance == bestDistance -> ambiguous = true
            }
        }
        val unique = best != null && !ambiguous
        return Result(if (unique) best else null, matched, ambiguous)
    }

    /** 类型名。 */
    fun javaTypeName(type: Class<*>): String =
            if (type.isArray) javaTypeName(type.componentType!!) + "[]" else type.name
}
