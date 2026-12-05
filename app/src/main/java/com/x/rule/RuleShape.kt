package com.x.rule

/** 字符串匹配方式。 */
enum class MatchMode(private val token: String) {
    EQUALS("equals"),
    CONTAINS("contains"),
    STARTS_WITH("startsWith"),
    ENDS_WITH("endsWith"),
    REGEX("regex");

    companion object {
        fun of(raw: String?): MatchMode? =
                entries.firstOrNull { it.token.equals(raw, ignoreCase = true) }
    }
}

/** 集合条件（注解、接口、字段、方法）的匹配方式。 */
enum class SetMode(private val token: String) {
    CONTAINS("contains"),
    EQUALS("equals");

    companion object {
        fun of(raw: String?): SetMode? =
                entries.firstOrNull { it.token.equals(raw, ignoreCase = true) }
    }
}

/** 一条字符串条件。 */
data class MatchPattern(
        val value: String,
        val mode: MatchMode = MatchMode.EQUALS,
        val ignoreCase: Boolean = false
)

/** 访问标志条件：按位全等或包含。 */
data class AccessFlag(val mask: Int, val contains: Boolean = false)

/** 一个数字常量及其编码宽度。 */
data class NumberPattern(val value: Long, val type: String? = null)

/** 注解元素的值条件。 */
data class AnnotationValueShape(
        /** byte、short、int、long、float、double、number、bool、string、class、method、enum、array、annotation、null。 */
        val kind: String,
        val text: String? = null,
        val textMode: MatchMode = MatchMode.EQUALS,
        val textIgnoreCase: Boolean = false,
        val number: Double? = null,
        val flag: Boolean? = null,
        val methodValue: MethodRef? = null,
        val enumValue: FieldShape? = null,
        val annotationValue: AnnotationShape? = null,
        val values: List<AnnotationValueShape> = emptyList(),
        val valueCount: IntRange? = null,
        val valueMode: SetMode = SetMode.CONTAINS
)

/** 注解元素条件。 */
data class AnnotationElementShape(
        val name: MatchPattern? = null,
        val value: AnnotationValueShape? = null
)

/** 注解条件：类型、保留策略、适用元素、元素值与注解内字符串。 */
data class AnnotationShape(
        val type: MatchPattern? = null,
        val typeShape: ClassShape? = null,
        /** source、class、runtime。 */
        val policy: String? = null,
        /** type、field、method、parameter、constructor、localVariable、annotationType、package、typeParameter、typeUse。 */
        val targetElementTypes: List<String> = emptyList(),
        val targetMode: SetMode = SetMode.CONTAINS,
        val usingStrings: List<MatchPattern> = emptyList(),
        val elements: List<AnnotationElementShape> = emptyList(),
        val elementMode: SetMode = SetMode.CONTAINS,
        val elementCount: IntRange? = null
) {
    companion object {
        /** 只约束注解类型的简写。 */
        fun ofType(type: MatchPattern): AnnotationShape = AnnotationShape(type = type)
    }
}

/** 一组方法条件，用于字段读写方法与调用/被调用关系。 */
data class MethodGroup(
        val methods: List<MethodShape> = emptyList(),
        val count: IntRange? = null,
        val mode: SetMode = SetMode.CONTAINS
)

/** 方法体对某个字段的访问条件。 */
data class UsingFieldPattern(
        val type: MatchPattern? = null,
        val typeShape: ClassShape? = null,
        val name: MatchPattern? = null,
        val declaredClass: MatchPattern? = null,
        val declaredClassShape: ClassShape? = null,
        val accessFlags: AccessFlag? = null,
        val annotations: List<AnnotationShape> = emptyList(),
        val annotationCount: IntRange? = null,
        val annotationMode: SetMode = SetMode.CONTAINS,
        /** 读取该字段的方法组。 */
        val readMethods: MethodGroup? = null,
        /** 写入该字段的方法组。 */
        val writeMethods: MethodGroup? = null,
        /** any、read、write。 */
        val usingType: String = "any"
)

/** 调用关系里的方法条件，字段全空表示任意方法。 */
data class MethodRef(
        /** 完整方法签名，如 `Lcom/x/A;->m(I)V`。 */
        val descriptor: String? = null,
        val declaredClass: MatchPattern? = null,
        val declaredClassShape: ClassShape? = null,
        val name: MatchPattern? = null,
        val paramCount: Int? = null,
        val returnType: MatchPattern? = null,
        val returnTypeShape: ClassShape? = null
)

/** 单个位置上的参数条件。 */
data class ParameterShape(
        val type: MatchPattern? = null,
        val typeShape: ClassShape? = null,
        val annotations: List<AnnotationShape> = emptyList(),
        val annotationCount: IntRange? = null,
        val annotationMode: SetMode = SetMode.CONTAINS
)

/** 参数列表条件，按位置对应参数下标。 */
data class ParamShape(
        val count: IntRange? = null,
        val positional: List<ParameterShape> = emptyList()
)

/** 字段条件，用于类的字段组匹配。 */
data class FieldShape(
        val name: MatchPattern? = null,
        val type: MatchPattern? = null,
        val typeShape: ClassShape? = null,
        val descriptor: String? = null,
        val declaredClass: MatchPattern? = null,
        val declaredClassShape: ClassShape? = null,
        val accessFlags: AccessFlag? = null,
        val annotations: List<AnnotationShape> = emptyList(),
        val annotationCount: IntRange? = null,
        val annotationMode: SetMode = SetMode.CONTAINS,
        val readMethods: MethodGroup? = null,
        val writeMethods: MethodGroup? = null,
        val allOf: List<FieldShape> = emptyList(),
        val anyOf: List<FieldShape> = emptyList(),
        val noneOf: List<FieldShape> = emptyList(),
        val not: FieldShape? = null
)

/**
 * 方法侧的完整匹配条件，与引擎 matcher 的每一项一一对应。
 *
 * 规则顶层的简写字段（`methodName`、`paramCount`、`strings` 等）与此处条件同时成立。
 */
data class MethodShape(
        val name: MatchPattern? = null,
        /** 完整方法签名，如 `Lcom/x/A;->m(I)V`。 */
        val descriptor: String? = null,
        val declaredClass: MatchPattern? = null,
        val declaredClassShape: ClassShape? = null,
        val protoShorty: String? = null,
        val returnType: MatchPattern? = null,
        val returnTypeShape: ClassShape? = null,
        val paramTypes: List<MatchPattern> = emptyList(),
        val paramCount: Int? = null,
        val params: ParamShape? = null,
        val accessFlags: AccessFlag? = null,
        val usingStrings: List<MatchPattern> = emptyList(),
        val usingNumbers: List<NumberPattern> = emptyList(),
        val usingFields: List<UsingFieldPattern> = emptyList(),
        val invokes: List<MethodRef> = emptyList(),
        val invokeCount: IntRange? = null,
        val invokeMode: SetMode = SetMode.CONTAINS,
        val callerCount: IntRange? = null,
        val callers: List<MethodRef> = emptyList(),
        val callerMode: SetMode = SetMode.CONTAINS,
        val annotations: List<AnnotationShape> = emptyList(),
        val annotationCount: IntRange? = null,
        val annotationMode: SetMode = SetMode.CONTAINS,
        val opNames: List<String> = emptyList(),
        val opCodes: List<Int> = emptyList(),
        val opCodeMode: MatchMode = MatchMode.CONTAINS,
        val opCodeCount: IntRange? = null,
        val allOf: List<MethodShape> = emptyList(),
        val anyOf: List<MethodShape> = emptyList(),
        val noneOf: List<MethodShape> = emptyList(),
        val not: MethodShape? = null
) {
    /** 是否一个条件都没写。 */
    fun isEmpty(): Boolean = this == EMPTY

    companion object {
        val EMPTY = MethodShape()
    }
}

/** 类侧的完整匹配条件，与引擎的类 matcher 一一对应。 */
data class ClassShape(
        val name: MatchPattern? = null,
        val descriptor: String? = null,
        val source: MatchPattern? = null,
        val superClass: MatchPattern? = null,
        val superClassShape: ClassShape? = null,
        val interfaces: List<MatchPattern> = emptyList(),
        val interfaceShapes: List<ClassShape> = emptyList(),
        val interfaceCount: IntRange? = null,
        val interfaceMode: SetMode = SetMode.CONTAINS,
        val accessFlags: AccessFlag? = null,
        val annotations: List<AnnotationShape> = emptyList(),
        val annotationCount: IntRange? = null,
        val annotationMode: SetMode = SetMode.CONTAINS,
        val usingStrings: List<MatchPattern> = emptyList(),
        val fieldTypes: List<MatchPattern> = emptyList(),
        val fieldNames: List<MatchPattern> = emptyList(),
        val fieldAnnotations: List<AnnotationShape> = emptyList(),
        val fields: List<FieldShape> = emptyList(),
        val fieldMode: SetMode = SetMode.CONTAINS,
        val fieldCount: IntRange? = null,
        val methods: List<MethodShape> = emptyList(),
        val methodMode: SetMode = SetMode.CONTAINS,
        val methodCount: IntRange? = null,
        val anyOf: List<ClassShape> = emptyList(),
        val noneOf: List<ClassShape> = emptyList(),
        val not: ClassShape? = null
) {
    /** 是否一个条件都没写。 */
    fun isEmpty(): Boolean = this == EMPTY

    companion object {
        val EMPTY = ClassShape()
    }
}
