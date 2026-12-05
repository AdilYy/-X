package com.x.dex

import com.x.rule.AccessFlag
import com.x.rule.AnchorRule
import com.x.rule.AnnotationElementShape
import com.x.rule.AnnotationShape
import com.x.rule.AnnotationValueShape
import com.x.rule.ClassShape
import com.x.rule.FieldShape
import com.x.rule.MatchMode
import com.x.rule.MatchPattern
import com.x.rule.MethodGroup
import com.x.rule.MethodRef
import com.x.rule.MethodShape
import com.x.rule.NumberPattern
import com.x.rule.ParamShape
import com.x.rule.ParameterShape
import com.x.rule.SetMode
import com.x.rule.UsingFieldPattern
import org.luckypray.dexkit.query.NumberEncodeValueMatcherList
import org.luckypray.dexkit.query.enums.MatchType
import org.luckypray.dexkit.query.enums.OpCodeMatchType
import org.luckypray.dexkit.query.enums.RetentionPolicyType
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.enums.TargetElementType
import org.luckypray.dexkit.query.enums.UsingType
import org.luckypray.dexkit.query.matchers.AnnotationElementMatcher
import org.luckypray.dexkit.query.matchers.AnnotationElementsMatcher
import org.luckypray.dexkit.query.matchers.AnnotationEncodeArrayMatcher
import org.luckypray.dexkit.query.matchers.AnnotationMatcher
import org.luckypray.dexkit.query.matchers.AnnotationsMatcher
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.FieldsMatcher
import org.luckypray.dexkit.query.matchers.InterfacesMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.query.matchers.MethodsMatcher
import org.luckypray.dexkit.query.matchers.ParameterMatcher
import org.luckypray.dexkit.query.matchers.ParametersMatcher
import org.luckypray.dexkit.query.matchers.UsingFieldMatcher
import org.luckypray.dexkit.query.matchers.base.OpCodesMatcher
import org.luckypray.dexkit.query.matchers.base.TargetElementTypesMatcher

/**
 * 规则条件到引擎 matcher 的装配。
 *
 * 引擎支持的每一项条件都在这里有对应入口，规则顶层简写与 `methodShape` / `classShape` 合并生效。
 */
internal object DexKitMatchers {

    /**
     * 参数与返回类型统一成引擎认识的 Java 类型名。
     *
     * <p>引擎按 `java.util.ArrayList` 这种点号名比对，直接喂 `Ljava/util/ArrayList;` 会静默变成零候选，
     * 所以规则的两种写法都在这里归一，数组维度用 `[]` 表示。
     */
    internal fun javaTypeName(raw: String): String = com.x.rule.normalizedTypeName(raw)

    /** 顶层简写 + 完整方法条件；[stringsCovered] 表示字符串条件已由候选集保证。 */
    fun method(rule: AnchorRule, stringsCovered: Boolean = false): MethodMatcher = MethodMatcher().apply {
        if (!stringsCovered && rule.strings.isNotEmpty()) {
            if (rule.exactStrings) usingEqStrings(*rule.strings.toTypedArray())
            else usingStrings(*rule.strings.toTypedArray())
        }
        rule.methodName?.let { name(it) }
        rule.paramCount?.let { paramCount(it) }
        rule.paramTypes?.let { paramTypes(*it.map(::javaTypeName).toTypedArray()) }
        rule.returnType?.let { returnType(javaTypeName(it)) }
        rule.invokes.forEach { addInvoke(it) }
        rule.usingFields.forEach { addUsingField(it) }
        rule.methodShape?.let { allOf(listOf(shape(it))) }
        if (rule.anyOf.isNotEmpty()) anyOf(rule.anyOf.map { method(it) })
        if (rule.noneOf.isNotEmpty()) noneOf(rule.noneOf.map { method(it) })
    }

    /** 单独装配一段方法条件。 */
    fun shape(shape: MethodShape): MethodMatcher = MethodMatcher().also { fill(it, shape) }

    /** 类目标条件。 */
    fun clazz(rule: AnchorRule): ClassMatcher = ClassMatcher().also { matcher ->
        if (rule.classStrings.isNotEmpty()) matcher.usingStrings(*rule.classStrings.toTypedArray())
        rule.classShape?.let { fill(matcher, it) }
    }

    /** 单独装配一段类条件。 */
    fun shape(shape: ClassShape): ClassMatcher = ClassMatcher().also { fill(it, shape) }

    private fun fill(m: MethodMatcher, s: MethodShape) {
        s.name?.let { m.name(it.value, it.type(), it.ignoreCase) }
        s.descriptor?.let { m.descriptor(it) }
        s.declaredClass?.let { m.declaredClass(it.value, it.type(), it.ignoreCase) }
        s.declaredClassShape?.let { m.declaredClass(shape(it)) }
        s.protoShorty?.let { m.protoShorty(it) }
        s.returnType?.let { m.returnType(javaTypeName(it.value), it.type(), it.ignoreCase) }
        s.returnTypeShape?.let { m.returnType(shape(it)) }
        s.paramTypes.forEach { m.addParamType(javaTypeName(it.value), it.type(), it.ignoreCase) }
        s.paramCount?.let { m.paramCount(it) }
        s.params?.let { m.params(parameters(it)) }
        s.accessFlags?.let { m.accessFlags(it.mask, it.match()) }
        s.usingStrings.forEach { m.addUsingString(it.value, it.type(), it.ignoreCase) }
        numbers(s)?.let { m.usingNumbers(it) }
        s.usingFields.forEach { m.addUsingField(usingField(it)) }
        group(s.invokes, s.invokeCount, s.invokeMode)?.let { m.invokeMethods(it) }
        group(s.callers, s.callerCount, s.callerMode)?.let { m.callerMethods(it) }
        annotations(s.annotations, s.annotationCount, s.annotationMode)?.let { m.annotations(it) }
        opCodes(s)?.let { m.opCodes(it) }
        if (s.allOf.isNotEmpty()) m.allOf(s.allOf.map { shape(it) })
        if (s.anyOf.isNotEmpty()) m.anyOf(s.anyOf.map { shape(it) })
        if (s.noneOf.isNotEmpty()) m.noneOf(s.noneOf.map { shape(it) })
        s.not?.let { m.not(shape(it)) }
    }

    private fun fill(c: ClassMatcher, s: ClassShape) {
        s.name?.let { c.className(it.value, it.type(), it.ignoreCase) }
        s.descriptor?.let { c.descriptor(it) }
        s.source?.let { c.source(it.value, it.type(), it.ignoreCase) }
        s.superClass?.let { c.superClass(it.value, it.type(), it.ignoreCase) }
        s.superClassShape?.let { c.superClass(shape(it)) }
        interfaces(s)?.let { c.interfaces(it) }
        s.accessFlags?.let { c.accessFlags(it.mask, it.match()) }
        annotations(s.annotations, s.annotationCount, s.annotationMode)?.let { c.annotations(it) }
        s.usingStrings.forEach { c.addUsingString(it.value, it.type(), it.ignoreCase) }
        fields(s)?.let { c.fields(it) }
        methods(s)?.let { c.methods(it) }
        if (s.anyOf.isNotEmpty()) c.anyOf(s.anyOf.map { shape(it) })
        if (s.noneOf.isNotEmpty()) c.noneOf(s.noneOf.map { shape(it) })
        s.not?.let { c.not(shape(it)) }
    }

    private fun fill(f: FieldMatcher, s: FieldShape) {
        s.name?.let { f.name(it.value, it.type(), it.ignoreCase) }
        s.type?.let { f.type(it.value, it.type(), it.ignoreCase) }
        s.typeShape?.let { f.type(shape(it)) }
        s.descriptor?.let { f.descriptor(it) }
        s.declaredClass?.let { f.declaredClass(it.value, it.type(), it.ignoreCase) }
        s.declaredClassShape?.let { f.declaredClass(shape(it)) }
        s.accessFlags?.let { f.accessFlags(it.mask, it.match()) }
        annotations(s.annotations, s.annotationCount, s.annotationMode)?.let { f.annotations(it) }
        group(s.readMethods)?.let { f.readMethods(it) }
        group(s.writeMethods)?.let { f.writeMethods(it) }
        if (s.allOf.isNotEmpty()) f.allOf(s.allOf.map { field(it) })
        if (s.anyOf.isNotEmpty()) f.anyOf(s.anyOf.map { field(it) })
        if (s.noneOf.isNotEmpty()) f.noneOf(s.noneOf.map { field(it) })
        s.not?.let { f.not(field(it)) }
    }

    private fun field(s: FieldShape): FieldMatcher = FieldMatcher().also { fill(it, s) }

    private fun interfaces(s: ClassShape): InterfacesMatcher? {
        if (s.interfaces.isEmpty() && s.interfaceShapes.isEmpty() && s.interfaceCount == null) return null
        val matcher = InterfacesMatcher()
        s.interfaces.forEach { matcher.add(it.value, it.type(), it.ignoreCase) }
        s.interfaceShapes.forEach { matcher.add(shape(it)) }
        if (s.interfaces.isNotEmpty() || s.interfaceShapes.isNotEmpty()) {
            matcher.matchType(s.interfaceMode.match())
        }
        s.interfaceCount?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun FieldsMatcher.addFieldForType(p: MatchPattern) {
        if (p.mode == MatchMode.EQUALS && !p.ignoreCase) addForType(p.value)
        else add(FieldMatcher().type(p.value, p.type(), p.ignoreCase))
    }

    private fun FieldsMatcher.addFieldForName(p: MatchPattern) {
        if (p.mode == MatchMode.EQUALS && !p.ignoreCase) addForName(p.value)
        else add(FieldMatcher().name(p.value, p.type(), p.ignoreCase))
    }

    private fun fields(s: ClassShape): FieldsMatcher? {
        if (s.fields.isEmpty() && s.fieldAnnotations.isEmpty() && s.fieldCount == null &&
                s.fieldTypes.isEmpty() && s.fieldNames.isEmpty()) return null
        val matcher = FieldsMatcher()
        s.fields.forEach { matcher.add(field(it)) }
        s.fieldAnnotations.forEach { matcher.add(FieldMatcher().addAnnotation(annotation(it))) }
        s.fieldTypes.forEach { matcher.addFieldForType(it) }
        s.fieldNames.forEach { matcher.addFieldForName(it) }
        if (s.fields.isNotEmpty()) matcher.matchType(s.fieldMode.match())
        s.fieldCount?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun methods(s: ClassShape): MethodsMatcher? {
        if (s.methods.isEmpty() && s.methodCount == null) return null
        val matcher = MethodsMatcher()
        s.methods.forEach { matcher.add(shape(it)) }
        if (s.methods.isNotEmpty()) matcher.matchType(s.methodMode.match())
        s.methodCount?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun methodRef(ref: MethodRef): MethodMatcher = MethodMatcher().apply {
        ref.descriptor?.let { descriptor(it) }
        ref.declaredClass?.let { declaredClass(it.value, it.type(), it.ignoreCase) }
        ref.declaredClassShape?.let { declaredClass(shape(it)) }
        ref.name?.let { name(it.value, it.type(), it.ignoreCase) }
        ref.paramCount?.let { paramCount(it) }
        ref.returnType?.let { returnType(javaTypeName(it.value), it.type(), it.ignoreCase) }
        ref.returnTypeShape?.let { returnType(shape(it)) }
    }

    private fun group(refs: List<MethodRef>, count: IntRange?, mode: SetMode): MethodsMatcher? {
        if (refs.isEmpty() && count == null) return null
        val matcher = MethodsMatcher()
        refs.forEach { matcher.add(methodRef(it)) }
        if (refs.isNotEmpty()) matcher.matchType(mode.match())
        count?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun group(g: MethodGroup?): MethodsMatcher? {
        if (g == null) return null
        if (g.methods.isEmpty() && g.count == null) return null
        val matcher = MethodsMatcher()
        g.methods.forEach { matcher.add(shape(it)) }
        if (g.methods.isNotEmpty()) matcher.matchType(g.mode.match())
        g.count?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun annotations(
            patterns: List<AnnotationShape>,
            count: IntRange?,
            mode: SetMode
    ): AnnotationsMatcher? {
        if (patterns.isEmpty() && count == null) return null
        val matcher = AnnotationsMatcher()
        patterns.forEach { matcher.add(annotation(it)) }
        if (patterns.isNotEmpty()) matcher.matchType(mode.match())
        count?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun annotation(s: AnnotationShape): AnnotationMatcher = AnnotationMatcher().apply {
        s.type?.let { type(it.value, it.type(), it.ignoreCase) }
        s.typeShape?.let { type(shape(it)) }
        s.policy?.let { policy(policyOf(it)) }
        if (s.targetElementTypes.isNotEmpty()) {
            targetElementTypes(
                    TargetElementTypesMatcher()
                            .types(*s.targetElementTypes.map { targetOf(it) }.toTypedArray())
                            .matchType(s.targetMode.match()))
        }
        s.usingStrings.forEach { addUsingString(it.value, it.type(), it.ignoreCase) }
        if (s.elements.isNotEmpty() || s.elementCount != null) {
            val matcher = AnnotationElementsMatcher()
            s.elements.forEach { matcher.add(element(it)) }
            if (s.elements.isNotEmpty()) matcher.matchType(s.elementMode.match())
            s.elementCount?.let { matcher.count(it.first, it.last) }
            elements(matcher)
        }
    }

    private fun element(s: AnnotationElementShape): AnnotationElementMatcher =
            AnnotationElementMatcher().apply {
                s.name?.let { name(it.value, it.type(), it.ignoreCase) }
                s.value?.let { value(it) }
            }

    private fun AnnotationElementMatcher.value(v: AnnotationValueShape) {
        when (v.kind) {
            "byte" -> byteValue(v.number!!.toInt().toByte())
            "short" -> shortValue(v.number!!.toInt().toShort())
            "int" -> intValue(v.number!!.toInt())
            "long" -> longValue(v.number!!.toLong())
            "float" -> floatValue(v.number!!.toFloat())
            "double" -> doubleValue(v.number!!)
            "number" -> numberValue(v.number!!)
            "bool" -> boolValue(v.flag!!)
            "string" -> stringValue(v.text!!, v.textMode.type(), v.textIgnoreCase)
            "class" -> classValue(v.text!!, v.textMode.type(), v.textIgnoreCase)
            "method" -> methodValue(methodRef(v.methodValue!!))
            "enum" -> enumValue(field(v.enumValue!!))
            "array" -> arrayValue(array(v))
            "annotation" -> annotationValue(annotation(v.annotationValue!!))
            "null" -> nullValue()
        }
    }

    private fun array(v: AnnotationValueShape): AnnotationEncodeArrayMatcher {
        val matcher = AnnotationEncodeArrayMatcher()
        v.values.forEach { item ->
            when (item.kind) {
                "byte" -> matcher.addByte(item.number!!.toInt().toByte())
                "short" -> matcher.addShort(item.number!!.toInt().toShort())
                "int" -> matcher.addInt(item.number!!.toInt())
                "long" -> matcher.addLong(item.number!!.toLong())
                "float" -> matcher.addFloat(item.number!!.toFloat())
                "double" -> matcher.addDouble(item.number!!)
                "number" -> matcher.addNumber(item.number!!)
                "bool" -> matcher.addBool(item.flag!!)
                "string" -> matcher.addString(item.text!!, item.textMode.type(), item.textIgnoreCase)
                "class" -> matcher.addClass(item.text!!, item.textMode.type(), item.textIgnoreCase)
                "method" -> matcher.addMethod(methodRef(item.methodValue!!))
                "enum" -> matcher.addEnum(field(item.enumValue!!))
                "annotation" -> matcher.addAnnotation(annotation(item.annotationValue!!))
                "null" -> matcher.addNull()
            }
        }
        if (v.values.isNotEmpty()) matcher.matchType(v.valueMode.match())
        v.valueCount?.let { matcher.count(it.first, it.last) }
        return matcher
    }

    private fun opCodes(s: MethodShape): OpCodesMatcher? {
        if (s.opNames.isEmpty() && s.opCodes.isEmpty() && s.opCodeCount == null) return null
        val matcher = OpCodesMatcher()
        if (s.opNames.isNotEmpty()) matcher.opNames(s.opNames.toTypedArray())
        if (s.opCodes.isNotEmpty()) matcher.opCodes(s.opCodes.toTypedArray())
        if (s.opNames.isNotEmpty() || s.opCodes.isNotEmpty()) matcher.matchType(s.opCodeMode.opCode())
        s.opCodeCount?.let { matcher.size(it.first, it.last) }
        return matcher
    }

    private fun numbers(s: MethodShape): NumberEncodeValueMatcherList? {
        if (s.usingNumbers.isEmpty()) return null
        val list = NumberEncodeValueMatcherList()
        s.usingNumbers.forEach { addNumber(list, it) }
        return list
    }

    private fun addNumber(list: NumberEncodeValueMatcherList, number: NumberPattern) {
        when (number.type) {
            "byte" -> list.addByte(number.value.toByte())
            "short" -> list.addShort(number.value.toShort())
            "int" -> list.addInt(number.value.toInt())
            "float" -> list.addFloat(number.value.toFloat())
            "double" -> list.addDouble(number.value.toDouble())
            else -> list.addLong(number.value)
        }
    }

    private fun usingField(p: UsingFieldPattern): UsingFieldMatcher = UsingFieldMatcher().apply {
        p.type?.let { type(it.value, it.type(), it.ignoreCase) }
        p.typeShape?.let { type(shape(it)) }
        p.name?.let { name(it.value, it.type(), it.ignoreCase) }
        p.declaredClass?.let { declaredClass(it.value, it.type(), it.ignoreCase) }
        p.declaredClassShape?.let { declaredClass(shape(it)) }
        p.accessFlags?.let { accessFlags(it.mask, it.match()) }
        annotations(p.annotations, p.annotationCount, p.annotationMode)?.let { annotations(it) }
        group(p.readMethods)?.let { readMethods(it) }
        group(p.writeMethods)?.let { writeMethods(it) }
        usingType(p.usingType())
    }

    private fun parameters(p: ParamShape): ParametersMatcher = ParametersMatcher().apply {
        p.count?.let { count(it.first, it.last) }
        p.positional.forEach { add(parameter(it)) }
    }

    private fun parameter(p: ParameterShape): ParameterMatcher = ParameterMatcher().apply {
        p.type?.let { type(it.value, it.type(), it.ignoreCase) }
        p.typeShape?.let { type(shape(it)) }
        annotations(p.annotations, p.annotationCount, p.annotationMode)?.let { annotations(it) }
    }

    /** 未指定字段访问方向时按任意方向处理。 */
    private fun UsingFieldPattern.usingType(): UsingType = when (usingType.lowercase()) {
        "read" -> UsingType.Read
        "write" -> UsingType.Write
        else -> UsingType.Any
    }

    private fun policyOf(raw: String): RetentionPolicyType = when (raw.lowercase()) {
        "source" -> RetentionPolicyType.Source
        "class" -> RetentionPolicyType.Class
        else -> RetentionPolicyType.Runtime
    }

    private fun targetOf(raw: String): TargetElementType = when (raw.lowercase()) {
        "field" -> TargetElementType.Field
        "method" -> TargetElementType.Method
        "parameter" -> TargetElementType.Parameter
        "constructor" -> TargetElementType.Constructor
        "localvariable" -> TargetElementType.LocalVariable
        "annotationtype" -> TargetElementType.AnnotationType
        "package" -> TargetElementType.Package
        "typeparameter" -> TargetElementType.TypeParameter
        "typeuse" -> TargetElementType.TypeUse
        else -> TargetElementType.Type
    }

    private fun AccessFlag.match(): MatchType = if (contains) MatchType.Contains else MatchType.Equals

    private fun SetMode.match(): MatchType =
            if (this == SetMode.EQUALS) MatchType.Equals else MatchType.Contains

    private fun MatchPattern.type(): StringMatchType = mode.type()

    private fun MatchMode.type(): StringMatchType = when (this) {
        MatchMode.EQUALS -> StringMatchType.Equals
        MatchMode.CONTAINS -> StringMatchType.Contains
        MatchMode.STARTS_WITH -> StringMatchType.StartsWith
        MatchMode.ENDS_WITH -> StringMatchType.EndsWith
        MatchMode.REGEX -> StringMatchType.SimilarRegex
    }

    private fun MatchMode.opCode(): OpCodeMatchType = when (this) {
        MatchMode.EQUALS -> OpCodeMatchType.Equals
        MatchMode.STARTS_WITH -> OpCodeMatchType.StartsWith
        MatchMode.ENDS_WITH -> OpCodeMatchType.EndsWith
        else -> OpCodeMatchType.Contains
    }
}
