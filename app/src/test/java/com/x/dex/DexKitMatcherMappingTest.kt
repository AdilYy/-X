package com.x.dex

import com.x.rule.AccessFlag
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luckypray.dexkit.query.enums.MatchType
import org.luckypray.dexkit.query.enums.NumberEncodeValueType
import org.luckypray.dexkit.query.enums.OpCodeMatchType
import org.luckypray.dexkit.query.enums.UsingType

/** 规则条件必须逐项落到引擎 matcher 上，不能有字段被吞掉。 */
class DexKitMatcherMappingTest {

    private fun fullMethodShape() = MethodShape(
            name = MatchPattern("onMsg", MatchMode.STARTS_WITH),
            descriptor = "Lcom/x/A;->onMsg(Ljava/util/ArrayList;)V",
            declaredClass = MatchPattern("Lcom/x/A;"),
            declaredClassShape = ClassShape(name = MatchPattern("A")),
            protoShorty = "VL",
            returnType = MatchPattern("void"),
            returnTypeShape = ClassShape(name = MatchPattern("void")),
            paramTypes = listOf(MatchPattern("Ljava/util/ArrayList;")),
            paramCount = 1,
            params = ParamShape(
                    count = 1..1,
                    positional = listOf(
                            ParameterShape(
                                    type = MatchPattern("Ljava/util/List;"),
                                    annotations = listOf(
                                            AnnotationShape.ofType(MatchPattern("Lcom/x/P;")))))),
            accessFlags = AccessFlag(1, contains = true),
            usingStrings = listOf(MatchPattern("msg")),
            usingNumbers = listOf(NumberPattern(1), NumberPattern(2, "int")),
            usingFields = listOf(
                    UsingFieldPattern(
                            type = MatchPattern("Lcom/x/B;"),
                            accessFlags = AccessFlag(1, contains = true),
                            annotations = listOf(AnnotationShape.ofType(MatchPattern("Lcom/x/FA;"))),
                            annotationCount = 1..2,
                            readMethods = MethodGroup(methods = listOf(MethodShape(name = MatchPattern("r")))),
                            writeMethods = MethodGroup(methods = listOf(MethodShape(name = MatchPattern("w")))),
                            usingType = "read")),
            invokes = listOf(MethodRef(descriptor = "Lcom/x/C;->d()V")),
            invokeCount = 1..5,
            invokeMode = SetMode.EQUALS,
            callerCount = 1..3,
            callers = listOf(MethodRef(name = MatchPattern("caller"))),
            callerMode = SetMode.EQUALS,
            annotations = listOf(AnnotationShape.ofType(MatchPattern("Lcom/x/Ann;"))),
            annotationCount = 0..2,
            annotationMode = SetMode.EQUALS,
            opNames = listOf("invoke-virtual"),
            opCodes = listOf(0x6e),
            opCodeMode = MatchMode.STARTS_WITH,
            opCodeCount = 2..4,
            allOf = listOf(MethodShape(name = MatchPattern("a"))),
            anyOf = listOf(MethodShape(name = MatchPattern("b"))),
            noneOf = listOf(MethodShape(name = MatchPattern("c"))),
            not = MethodShape(name = MatchPattern("d"))
    )

    @Test
    fun methodShapeEveryFieldReachesMatcher() {
        val m = DexKitMatchers.shape(fullMethodShape())
        val classMatcher = call(m, "getClassMatcher")
        assertNotNull("declaredClass", classMatcher)
        assertNotNull("declaredClassShape", call(classMatcher!!, "getClassNameMatcher"))
        assertTrue("protoShorty", call(m, "getProtoShortyMatcher") == "VL")
        val returnMatcher = call(m, "getReturnTypeMatcher")
        assertNotNull("returnTypeShape", returnMatcher?.let { call(it, "getClassNameMatcher") })
        assertNotNull("paramCount/paramTypes", call(m, "getParamsMatcher"))
        assertNotNull("accessFlags", call(m, "getAccessFlagsMatcher"))
        assertCount(m, "getUsingStringsMatcher", 1)
        assertCount(m, "getUsingFieldsMatcher", 1)
        assertCount(m, "getUsingNumbersMatcher", 2)
        assertNotNull("invokes", call(m, "getInvokeMethodsMatcher"))
        assertNotNull("callers", call(m, "getCallerMethodsMatcher"))
        assertNotNull("annotations", call(m, "getAnnotationsMatcher"))
        assertNotNull("opCodes", call(m, "getOpCodesMatcher"))
        assertCount(m, "getAllOfMatchers", 1)
        assertCount(m, "getAnyOfMatchers", 1)
        // not 与 noneOf 都落在同一个排除列表里。
        assertCount(m, "getNoneOfMatchers", 2)
    }

    @Test
    fun groupModesReachMatcher() {
        val m = DexKitMatchers.shape(fullMethodShape())
        assertEquals(MatchType.Equals, call(call(m, "getInvokeMethodsMatcher")!!, "getMatchType"))
        assertEquals(MatchType.Equals, call(call(m, "getCallerMethodsMatcher")!!, "getMatchType"))
        assertEquals(MatchType.Equals, call(call(m, "getAnnotationsMatcher")!!, "getMatchType"))
        val annotations = call(m, "getAnnotationsMatcher")!!
        assertNotNull("annotationCount", call(annotations, "getRangeMatcher"))
    }

    /** 引擎只认点号类型名，描述符写法必须归一，否则规则会静默变成零候选。 */
    @Test
    fun typeNamesNormalizeToJavaForm() {
        assertEquals("java.util.ArrayList", DexKitMatchers.javaTypeName("Ljava/util/ArrayList;"))
        assertEquals("java.lang.String", DexKitMatchers.javaTypeName("java.lang.String"))
        assertEquals("void", DexKitMatchers.javaTypeName("V"))
        assertEquals("int", DexKitMatchers.javaTypeName("int"))
        assertEquals("byte[]", DexKitMatchers.javaTypeName("[B"))
        assertEquals("java.lang.String[]", DexKitMatchers.javaTypeName("[Ljava/lang/String;"))
    }

    @Test fun topLevelAndShapeConstraintsBothReachMatcher() {
        val matcher = DexKitMatchers.method(com.x.rule.AnchorRule("t", paramCount = 2,
                methodName = "top", methodShape = MethodShape(name = MatchPattern("shape"), paramCount = 1)))
        assertNotNull(call(matcher, "getNameMatcher"))
        assertNotNull(call(matcher, "getParamsMatcher"))
        val shape = (call(matcher, "getAllOfMatchers") as List<*>).single()!!
        assertNotNull(call(shape, "getNameMatcher"))
        assertNotNull(call(shape, "getParamsMatcher"))
    }

    @Test
    fun numberEncodeTypeIsPreserved() {
        val numbers = call(DexKitMatchers.shape(fullMethodShape()), "getUsingNumbersMatcher") as List<*>
        assertEquals(NumberEncodeValueType.LongValue, call(numbers[0]!!, "getType"))
        assertEquals(NumberEncodeValueType.IntValue, call(numbers[1]!!, "getType"))
    }

    @Test
    fun annotationShapeEveryFieldReachesMatcher() {
        val annotation = AnnotationShape(
                type = MatchPattern("Lcom/x/Ann;"),
                typeShape = ClassShape(name = MatchPattern("Ann")),
                policy = "runtime",
                targetElementTypes = listOf("type", "method"),
                targetMode = SetMode.EQUALS,
                usingStrings = listOf(MatchPattern("x")),
                elements = listOf(
                        AnnotationElementShape(
                                name = MatchPattern("v"),
                                value = AnnotationValueShape(
                                        kind = "string",
                                        text = "abc",
                                        textMode = MatchMode.CONTAINS))),
                elementMode = SetMode.EQUALS,
                elementCount = 1..2)
        val matcher = DexKitMatchers.shape(MethodShape(annotations = listOf(annotation)))
        val annotations = call(matcher, "getAnnotationsMatcher")!!
        val single = (call(annotations, "getAnnotationsMatcher") as List<*>).single()!!
        assertNotNull("annotationType", call(single, "getTypeMatcher"))
        assertNotNull("annotationPolicy", call(single, "getPolicy"))
        assertNotNull("annotationTargets", call(single, "getTargetElementTypesMatcher"))
        assertCount(single, "getUsingStringsMatcher", 1)
        val elements = call(single, "getElementsMatcher")
        assertNotNull("annotationElements", elements)
        assertEquals(MatchType.Equals, call(elements!!, "getMatchType"))
        assertNotNull("annotationElementCount", call(elements, "getRangeMatcher"))
        val element = (call(elements, "getElementsMatcher") as List<*>).single()!!
        assertNotNull("elementName", call(element, "getNameMatcher"))
        assertNotNull("elementValue", call(element, "getValueMatcher"))
    }

    @Test
    fun opCodeModeAndCountReachMatcher() {
        val matcher = call(DexKitMatchers.shape(fullMethodShape()), "getOpCodesMatcher")!!
        assertEquals(OpCodeMatchType.StartsWith, call(matcher, "getMatchType"))
        assertNotNull("opCodeCount", call(matcher, "getRangeMatcher"))
    }

    @Test
    fun positionalParamsReachMatcher() {
        val m = DexKitMatchers.shape(
                MethodShape(
                        params = ParamShape(
                                count = 1..1,
                                positional = listOf(
                                        ParameterShape(
                                                type = MatchPattern("Lcom/x/A;"),
                                                annotations = listOf(
                                                        AnnotationShape.ofType(MatchPattern("Lcom/x/P;"))),
                                                annotationCount = 1..2,
                                                annotationMode = SetMode.EQUALS)))))
        val params = call(m, "getParamsMatcher")!!
        assertNotNull("paramCount", call(params, "getRangeMatcher"))
        val list = call(params, "getParamsMatcher") as List<*>
        assertEquals(1, list.size)
        val parameter = list.single()!!
        assertNotNull("positionType", call(parameter, "getTypeMatcher"))
        val annotations = call(parameter, "getAnnotationsMatcher")
        assertNotNull("positionAnnotations", annotations)
        assertEquals(MatchType.Equals, call(annotations!!, "getMatchType"))
        assertNotNull("positionAnnotationCount", call(annotations, "getRangeMatcher"))
    }

    @Test
    fun usingFieldKeepsDirectionAndConditions() {
        val m = DexKitMatchers.shape(
                MethodShape(usingFields = listOf(fullMethodShape().usingFields.single())))
        val usingField = (call(m, "getUsingFieldsMatcher") as List<*>).single()!!
        assertEquals(UsingType.Read, call(usingField, "getUsingType"))
        val field = call(usingField, "getMatcher")!!
        assertNotNull("usingFieldAccessFlags", call(field, "getAccessFlagsMatcher"))
        assertNotNull("usingFieldAnnotations", call(field, "getAnnotationsMatcher"))
        assertNotNull("usingFieldRead", call(field, "getGetMethodsMatcher"))
        assertNotNull("usingFieldWrite", call(field, "getPutMethodsMatcher"))
    }

    @Test
    fun classShapeEveryFieldReachesMatcher() {
        val matcher = DexKitMatchers.shape(
                ClassShape(
                        name = MatchPattern("MsgService", MatchMode.CONTAINS),
                        descriptor = "Lcom/x/A;",
                        source = MatchPattern("A.java"),
                        superClass = MatchPattern("Lcom/x/Base;"),
                        superClassShape = ClassShape(name = MatchPattern("Base")),
                        interfaces = listOf(MatchPattern("Lcom/x/I;")),
                        interfaceShapes = listOf(ClassShape(name = MatchPattern("J"))),
                        interfaceCount = 2..4,
                        interfaceMode = SetMode.EQUALS,
                        accessFlags = AccessFlag(1),
                        annotations = listOf(AnnotationShape.ofType(MatchPattern("Lcom/x/Ann;"))),
                        annotationCount = 1..2,
                        annotationMode = SetMode.EQUALS,
                        usingStrings = listOf(MatchPattern("msg", MatchMode.CONTAINS)),
                        fieldTypes = listOf(MatchPattern("Lcom/x/F;")),
                        fieldNames = listOf(MatchPattern("target")),
                        fieldAnnotations = listOf(
                                AnnotationShape.ofType(MatchPattern("Lcom/x/FA;"))),
                        fields = listOf(
                                FieldShape(
                                        name = MatchPattern("f"),
                                        typeShape = ClassShape(name = MatchPattern("T")),
                                        descriptor = "Lcom/x/A;->f:Lcom/x/T;",
                                        declaredClass = MatchPattern("Lcom/x/A;"),
                                        accessFlags = AccessFlag(8),
                                        annotations = listOf(AnnotationShape.ofType(MatchPattern("Lcom/x/FA;"))),
                                        annotationCount = 1..2,
                                        readMethods = MethodGroup(
                                                methods = listOf(MethodShape(name = MatchPattern("r")))),
                                        writeMethods = MethodGroup(
                                                methods = listOf(MethodShape(name = MatchPattern("w")))))),
                        fieldMode = SetMode.EQUALS,
                        fieldCount = 2..5,
                        methods = listOf(MethodShape(name = MatchPattern("m"))),
                        methodMode = SetMode.EQUALS,
                        methodCount = 1..3,
                        anyOf = listOf(ClassShape(name = MatchPattern("a"))),
                        noneOf = listOf(ClassShape(name = MatchPattern("b"))),
                        not = ClassShape(name = MatchPattern("c"))
                )
        )
        assertNotNull("className", call(matcher, "getClassNameMatcher"))
        assertNotNull("source", call(matcher, "getSourceMatcher"))
        val superClass = call(matcher, "getSuperClassMatcher")
        assertNotNull("superClassShape", superClass?.let { call(it, "getClassNameMatcher") })
        val interfaces = call(matcher, "getInterfacesMatcher")
        assertNotNull("interfaces", interfaces)
        assertEquals(MatchType.Equals, call(interfaces!!, "getMatchType"))
        assertNotNull("interfaceCount", call(interfaces, "getRangeMatcher"))
        assertNotNull("accessFlags", call(matcher, "getAccessFlagsMatcher"))
        val annotations = call(matcher, "getAnnotationsMatcher")
        assertNotNull("annotations", annotations)
        assertEquals(MatchType.Equals, call(annotations!!, "getMatchType"))
        assertNotNull("classAnnotationCount", call(annotations, "getRangeMatcher"))
        assertCount(matcher, "getUsingStringsMatcher", 1)
        val fields = call(matcher, "getFieldsMatcher")
        assertNotNull("fields", fields)
        assertEquals(MatchType.Equals, call(fields!!, "getMatchType"))
        assertNotNull("fieldCount", call(fields, "getRangeMatcher"))
        val fieldList = call(fields, "getFieldsMatcher") as List<*>
        assertTrue("fields 条目数 ${fieldList.size}", fieldList.size == 4)
        assertNotNull("fieldAnnotations 条目", call(fieldList[1]!!, "getAnnotationsMatcher"))
        assertNotNull("fieldTypes 条目", call(fieldList[2]!!, "getTypeMatcher"))
        assertNotNull("fieldNames 条目", call(fieldList[3]!!, "getNameMatcher"))
        val field = fieldList.first()!!
        assertNotNull("fieldName", call(field, "getNameMatcher"))
        assertNotNull("fieldTypeShape", call(field, "getTypeMatcher"))
        assertNotNull("fieldAnnotations", call(field, "getAnnotationsMatcher"))
        assertNotNull("fieldRead", call(field, "getGetMethodsMatcher"))
        assertNotNull("fieldWrite", call(field, "getPutMethodsMatcher"))
        val methods = call(matcher, "getMethodsMatcher")
        assertNotNull("methods", methods)
        assertEquals(MatchType.Equals, call(methods!!, "getMatchType"))
        assertNotNull("methodCount", call(methods, "getRangeMatcher"))
        assertCount(matcher, "getAnyOfMatchers", 1)
        // not 与 noneOf 都落在同一个排除列表里。
        assertCount(matcher, "getNoneOfMatchers", 2)
    }

    private fun assertCount(target: Any, getter: String, expected: Int) {
        val value = call(target, getter)
        assertTrue("$getter 不是集合: ${value?.javaClass}", value is Collection<*>)
        val actual = (value as Collection<*>).size
        assertTrue("$getter 期望 $expected 实际 $actual", actual == expected)
    }

    /** 反射调用 getter，避免依赖只写的 Kotlin 属性。 */
    private fun call(target: Any, getter: String): Any? {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            try {
                val method = type.getDeclaredMethod(getter)
                method.isAccessible = true
                return method.invoke(target)
            } catch (_: NoSuchMethodException) {
                type = type.superclass
            }
        }
        error("找不到 $getter")
    }
}
