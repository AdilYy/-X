package com.x.dex

import com.x.rule.AccessFlag
import com.x.rule.AnchorRule
import com.x.rule.MatchMode
import com.x.rule.MatchPattern
import com.x.rule.MethodShape

/**
 * 候选方法在索引数据上的条件核对。
 *
 * 覆盖方法名、参数个数、参数类型、返回类型、完整签名、访问标志以及备选与排除组；
 * 组内出现调用、字段、字符串等索引字段判定不了的条件时，规则整体仍交给引擎 matcher。
 */
internal object MethodFacts {

    /** 规则除字符串种子外的条件是否都能在索引数据上核对。 */
    fun filterable(rule: AnchorRule): Boolean {
        // 多字符串在引擎里按集合语义收窄，集合的成立方式不在本类覆盖范围内。
        if (rule.strings.size != 1) return false
        if (rule.invokes.isNotEmpty() || rule.usingFields.isNotEmpty()) return false
        if (rule.classShape != null) return false
        return rule.anyOf.all(::comparable) && rule.noneOf.all(::comparable) &&
                shapeFilterable(rule.methodShape)
    }

    /** 备选与排除组只能带当前候选上可核对的条件；组内自带的字符串证据没有种子可依。 */
    private fun comparable(rule: AnchorRule): Boolean =
            rule.strings.isEmpty() && rule.classStrings.isEmpty() && rule.classShape == null &&
                    rule.invokes.isEmpty() && rule.usingFields.isEmpty() &&
                    rule.anyOf.all(::comparable) && rule.noneOf.all(::comparable) &&
                    shapeFilterable(rule.methodShape)

    private fun shapeFilterable(shape: MethodShape?): Boolean {
        if (shape == null) return true
        return shape.params == null && shape.protoShorty == null &&
                shape.declaredClass == null && shape.declaredClassShape == null &&
                shape.returnTypeShape == null && shape.paramTypes.isEmpty() &&
                shape.usingStrings.isEmpty() && shape.usingNumbers.isEmpty() &&
                shape.usingFields.isEmpty() && shape.invokes.isEmpty() &&
                shape.invokeCount == null && shape.callers.isEmpty() && shape.callerCount == null &&
                shape.annotations.isEmpty() && shape.annotationCount == null &&
                shape.opNames.isEmpty() && shape.opCodes.isEmpty() && shape.opCodeCount == null &&
                shape.allOf.isEmpty() && shape.anyOf.isEmpty() && shape.noneOf.isEmpty() &&
                shape.not == null
    }

    /** 逐项核对候选方法的索引字段。 */
    fun matches(
            rule: AnchorRule,
            name: String,
            paramCount: Int,
            paramTypes: List<String>,
            returnType: String,
            descriptor: String,
            accessFlags: Int
    ): Boolean {
        rule.methodName?.let { if (name != it) return false }
        rule.paramCount?.let { if (paramCount != it) return false }
        rule.returnType?.let { if (returnType != DexKitMatchers.javaTypeName(it)) return false }
        rule.paramTypes?.let { expected ->
            if (paramTypes.size != expected.size) return false
            for (index in expected.indices) {
                if (paramTypes[index] != DexKitMatchers.javaTypeName(expected[index])) return false
            }
        }
        if (!rule.anyOf.isEmpty() && rule.anyOf.none {
                    matches(it, name, paramCount, paramTypes, returnType, descriptor, accessFlags)
                }) {
            return false
        }
        if (rule.noneOf.any {
                    matches(it, name, paramCount, paramTypes, returnType, descriptor, accessFlags)
                }) {
            return false
        }
        val shape = rule.methodShape ?: return true
        shape.name?.let { if (!it.accepts(name)) return false }
        shape.descriptor?.let { if (descriptor != it) return false }
        shape.paramCount?.let { if (paramCount != it) return false }
        shape.returnType?.let { if (!it.copy(value = DexKitMatchers.javaTypeName(it.value)).accepts(returnType)) return false }
        shape.accessFlags?.let { if (!it.accepts(accessFlags)) return false }
        return true
    }

    /** 字符串条件按模式比对。 */
    private fun MatchPattern.accepts(value: String): Boolean = when (mode) {
        MatchMode.EQUALS -> value.equals(this.value, ignoreCase)
        MatchMode.CONTAINS -> value.contains(this.value, ignoreCase)
        MatchMode.STARTS_WITH -> value.startsWith(this.value, ignoreCase)
        MatchMode.ENDS_WITH -> value.endsWith(this.value, ignoreCase)
        MatchMode.REGEX -> regex(ignoreCase).containsMatchIn(value)
    }

    private fun MatchPattern.regex(ignoreCase: Boolean): Regex =
            if (ignoreCase) Regex(value, RegexOption.IGNORE_CASE) else Regex(value)

    /** 访问标志按位包含或全等。 */
    private fun AccessFlag.accepts(flags: Int): Boolean =
            if (contains) (flags and mask) == mask else flags == mask
}
