package com.x.rule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** 规则集解析。 */
object RuleSetParser {

    /** 顶层规则允许出现的字段，拼错即报错。 */
    private val RULE_KEYS = setOf(
            "id", "name", "kind", "all", "minVersionCode", "maxVersionCode", "packagePrefix",
            "methodName", "paramCount", "returnType", "paramTypes", "descriptor",
            "strings", "exactStrings", "classStrings", "invokes", "usingFields",
            "anyOf", "noneOf", "methodShape", "classShape", "derive"
    )

    /** 派生条件允许出现的字段。 */
    private val DERIVE_KEYS = setOf(
            "from", "use", "paramCount", "returnType", "invokeParamCount", "invokeReturnType"
    )

    /** 派生方式，与派生定位器一一对应。 */
    private val DERIVE_USES = setOf("invoke", "paramReturnType", "invokeReturnType")

    /** 证据组只保留条件字段。 */
    private val GROUP_KEYS = setOf(
            "id", "name", "methodName", "paramCount", "returnType", "paramTypes", "descriptor",
            "strings", "exactStrings", "invokes", "usingFields", "methodShape", "classShape"
    )

    private val METHOD_SHAPE_KEYS = setOf(
            "name", "descriptor", "declaredClass", "declaredClassShape", "protoShorty", "returnType",
            "returnTypeShape", "paramTypes", "paramCount", "params", "accessFlags", "usingStrings",
            "usingNumbers", "usingFields", "invokes", "invokeCount", "invokeMode",
            "callerCount", "callers", "callerMode", "annotations", "annotationCount", "annotationMode",
            "opNames", "opCodes", "opCodeMode", "opCodeCount", "allOf", "anyOf", "noneOf", "not"
    )

    private val CLASS_SHAPE_KEYS = setOf(
            "name", "descriptor", "source", "superClass", "superClassShape", "interfaces",
            "interfaceShapes", "interfaceCount", "interfaceMode", "accessFlags", "annotations",
            "annotationCount", "annotationMode", "usingStrings", "fieldTypes", "fieldNames",
            "fieldAnnotations", "fields", "fieldMode", "fieldCount", "methods", "methodMode",
            "methodCount", "anyOf", "noneOf", "not"
    )

    private val PARAM_SHAPE_KEYS = setOf("count", "positional")

    private val PARAMETER_SHAPE_KEYS =
            setOf("type", "typeShape", "annotations", "annotationCount", "annotationMode")

    private val FIELD_SHAPE_KEYS = setOf(
            "name", "type", "typeShape", "descriptor", "declaredClass", "declaredClassShape",
            "accessFlags", "annotations", "annotationCount", "annotationMode", "readMethods",
            "writeMethods", "allOf", "anyOf", "noneOf", "not"
    )

    private val METHOD_GROUP_KEYS = setOf("methods", "count", "mode")

    private val PATTERN_KEYS = setOf("value", "match", "ignoreCase")
    private val FIELD_PATTERN_KEYS = setOf(
            "type", "typeShape", "name", "declaredClass", "declaredClassShape", "accessFlags",
            "annotations", "annotationCount", "annotationMode", "readMethods", "writeMethods",
            "usingType"
    )
    private val METHOD_REF_KEYS = setOf(
            "descriptor", "declaredClass", "declaredClassShape", "name", "paramCount",
            "returnType", "returnTypeShape"
    )
    private val ACCESS_FLAG_KEYS = setOf("mask", "contains")
    private val NUMBER_PATTERN_KEYS = setOf("value", "type")

    private val ANNOTATION_KEYS = setOf(
            "type", "typeShape", "policy", "targetElementTypes", "targetMode", "usingStrings",
            "elements", "elementMode", "elementCount"
    )
    private val ANNOTATION_ELEMENT_KEYS = setOf("name", "value")
    private val ANNOTATION_VALUE_KEYS = setOf(
            "kind", "text", "textMode", "textIgnoreCase", "number", "flag", "methodValue",
            "enumValue", "annotationValue", "values", "valueCount", "valueMode"
    )

    /** 数字编码宽度，与引擎的数字编码类型一致。 */
    private val NUMBER_TYPES = setOf("byte", "short", "int", "long", "float", "double")

    private val POLICIES = setOf("source", "class", "runtime")
    private val TARGET_TYPES = setOf(
            "type", "field", "method", "parameter", "constructor", "localvariable",
            "annotationtype", "package", "typeparameter", "typeuse"
    )
    private val VALUE_KINDS = setOf(
            "byte", "short", "int", "long", "float", "double", "number", "bool", "string",
            "class", "method", "enum", "array", "annotation", "null"
    )

    fun parse(json: String, origin: String): RuleSet {
        val root = Json.parseToJsonElement(json).asObject("规则集")
        require(root.keys.all { it in setOf("schemaVersion", "hostId", "rulesVersion", "signature", "rules") }) {
            "规则集出现未知字段"
        }
        val schema = root.int("schemaVersion") ?: 1
        require(schema == 1) { "不支持的 schemaVersion: $schema" }
        val hostId = root.str("hostId") ?: error("规则集缺少 hostId")
        val rulesVersion = root.int("rulesVersion") ?: 1
        val signature = root.str("signature")
        val array = root.array("rules") ?: JsonArray(emptyList())
        val rules = ArrayList<AnchorRule>(array.size)
        array.forEachIndexed { index, element ->
            rules.add(parseRule(element.asObject("规则 #$index"), null, top = true))
        }
        return RuleSet(schema, hostId, rulesVersion, origin, rules, signature)
    }

    private fun parseRule(o: JsonObject, fallbackId: String?, top: Boolean): AnchorRule {
        val id = o.str("id") ?: fallbackId ?: error("规则缺少 id")
        if (!top) {
            require(!o.containsKey("anyOf") && !o.containsKey("noneOf")) {
                "$id 证据组不支持嵌套 anyOf/noneOf"
            }
        }
        o.keys.forEach { key ->
            require(key in if (top) RULE_KEYS else GROUP_KEYS) { "$id 出现未知字段 $key" }
        }
        val usingFields = o.strList("usingFields")
        val anyOf = o.groups("anyOf", id)
        val noneOf = o.groups("noneOf", id)
        val kind = o.str("kind")
        require(kind == null || kind in setOf("method", "class")) { "$id kind 只支持 method、class" }
        var methodShape = o.obj("methodShape")?.let { parseMethodShape(it, id) }
        var classShape = o.obj("classShape")?.let { parseClassShape(it, id) }
        o.str("descriptor")?.let { descriptor ->
            if (kind == "class") {
                val current = classShape ?: ClassShape()
                require(current.descriptor == null || current.descriptor == descriptor) { "$id 类签名条件冲突" }
                classShape = current.copy(descriptor = descriptor)
            } else {
                val current = methodShape ?: MethodShape()
                require(current.descriptor == null || current.descriptor == descriptor) { "$id 方法签名条件冲突" }
                methodShape = current.copy(descriptor = descriptor)
            }
        }
        return AnchorRule(
                id = id,
                name = o.str("name") ?: "",
                strings = o.strList("strings"),
                exactStrings = o.bool("exactStrings"),
                classStrings = o.strList("classStrings"),
                invokes = o.strList("invokes"),
                usingFields = usingFields,
                anyOf = anyOf,
                noneOf = noneOf,
                methodName = o.str("methodName"),
                paramCount = o.int("paramCount"),
                returnType = o.str("returnType"),
                packagePrefix = o.str("packagePrefix"),
                kind = kind,
                all = o.bool("all"),
                minVersionCode = o.int("minVersionCode"),
                maxVersionCode = o.int("maxVersionCode"),
                paramTypes = if (o.containsKey("paramTypes")) o.strList("paramTypes") else null,
                methodShape = methodShape,
                classShape = classShape,
                derive = o.obj("derive")?.let { parseDerive(it, id) }
        ).also { rule ->
            require(rule.paramTypes?.all { it.isNotBlank() && normalizedTypeName(it) != "void" } != false) {
                "${rule.id} 参数类型不能为空或 void"
            }
            require(rule.paramCount == null || rule.paramCount >= 0) { "$id paramCount 不能为负" }
            require(rule.paramTypes == null || rule.paramCount == null ||
                    rule.paramTypes.size == rule.paramCount) {
                "${rule.id} 参数类型数量与 paramCount 不一致"
            }
            require(rule.minVersionCode == null || rule.minVersionCode > 0) { "${rule.id} 最小版本必须为正整数" }
            require(rule.maxVersionCode == null || rule.maxVersionCode > 0) { "${rule.id} 最大版本必须为正整数" }
            require(rule.minVersionCode == null || rule.maxVersionCode == null ||
                    rule.minVersionCode <= rule.maxVersionCode) { "${rule.id} 版本区间颠倒" }
            require(rule.usingFields.all { it.startsWith("L") && it.endsWith(";") }) {
                "${rule.id} usingFields 需为字段类型描述符，如 Lcom/x/MsgInfo;"
            }
            require(rule.methodShape == null || rule.kind != "class") {
                "${rule.id} 类规则的方法条件请写在 classShape.methods"
            }
            require(rule.anyOf.size != 1) { "${rule.id} anyOf 至少两组，单组请直接写条件" }
            require(rule.methodShape?.descriptor?.contains("->") != false) {
                "${rule.id} 方法条件的 descriptor 需为完整签名，如 Lcom/x/A;->m(I)V"
            }
            if (!top) {
                require(rule.classStrings.isEmpty()) { "${rule.id} 证据组不能用 classStrings，请写在顶层" }
                require(rule.packagePrefix == null) { "${rule.id} 证据组不能用 packagePrefix" }
                require(rule.anyOf.isEmpty() && rule.noneOf.isEmpty()) {
                    "${rule.id} 证据组不支持再嵌套 anyOf/noneOf"
                }
                return@also
            }
            // 证据组只带形状条件时没有索引入口，必须靠类或包收窄，否则每次都要扫全 dex。
            require(rule.anyOf.isEmpty() || rule.classStrings.isNotEmpty() ||
                    rule.strings.isNotEmpty() || rule.packagePrefix != null) {
                "${rule.id} anyOf 需配合 classStrings/strings/packagePrefix 限定扫描范围"
            }
            // 字段访问条件不走字符串索引，没有类或字符串约束会退化成全 dex 扫描。
            require(rule.usingFields.isEmpty() || rule.classStrings.isNotEmpty() ||
                    rule.strings.isNotEmpty() ||
                    rule.anyOf.any { it.classStrings.isNotEmpty() || it.strings.isNotEmpty() }) {
                "${rule.id} usingFields 需配合 classStrings/strings/anyOf 收窄范围"
            }
        }
    }

    private fun parseMethodShape(o: JsonObject, id: String): MethodShape {
        o.keys.forEach { key -> require(key in METHOD_SHAPE_KEYS) { "$id 方法条件出现未知字段 $key" } }
        val paramCount = o.int("paramCount")
        val paramTypes = o.patterns("paramTypes", id, MatchMode.CONTAINS)
        require(paramTypes.isEmpty() || paramCount == null || paramTypes.size == paramCount) {
            "$id 方法条件里参数类型数量与 paramCount 不一致"
        }
        val opCodeMode = o.matchModeOr("opCodeMode", id, MatchMode.CONTAINS)
        require(opCodeMode != MatchMode.REGEX) { "$id opCodeMode 不支持 regex" }
        return MethodShape(
                name = o.patternOrNull("name", id, MatchMode.EQUALS),
                descriptor = o.str("descriptor"),
                declaredClass = o.patternOrNull("declaredClass", id, MatchMode.EQUALS),
                declaredClassShape = o.obj("declaredClassShape")?.let { parseClassShape(it, id) },
                protoShorty = o.str("protoShorty"),
                returnType = o.patternOrNull("returnType", id, MatchMode.EQUALS),
                returnTypeShape = o.obj("returnTypeShape")?.let { parseClassShape(it, id) },
                paramTypes = paramTypes,
                paramCount = paramCount,
                params = o.obj("params")?.let { parseParamShape(it, id) },
                accessFlags = o.flagOrNull("accessFlags", id),
                usingStrings = o.patterns("usingStrings", id, MatchMode.CONTAINS),
                usingNumbers = o.numberPatterns("usingNumbers", id),
                usingFields = o.fieldPatterns("usingFields", id),
                invokes = o.methodRefs("invokes", id),
                invokeCount = o.rangeOrNull("invokeCount", id),
                invokeMode = o.setModeOr("invokeMode", id, SetMode.CONTAINS),
                callerCount = o.rangeOrNull("callerCount", id),
                callers = o.methodRefs("callers", id),
                callerMode = o.setModeOr("callerMode", id, SetMode.CONTAINS),
                annotations = o.annotationShapes("annotations", id),
                annotationCount = o.rangeOrNull("annotationCount", id),
                annotationMode = o.setModeOr("annotationMode", id, SetMode.CONTAINS),
                opNames = o.strList("opNames"),
                opCodes = o.intList("opCodes"),
                opCodeMode = opCodeMode,
                opCodeCount = o.rangeOrNull("opCodeCount", id),
                allOf = o.shapes("allOf", id) { parseMethodShape(it, id) },
                anyOf = o.shapes("anyOf", id) { parseMethodShape(it, id) },
                noneOf = o.shapes("noneOf", id) { parseMethodShape(it, id) },
                not = o.obj("not")?.let { parseMethodShape(it, id) }
        ).also { shape ->
            require(shape.usingFields.all { field ->
                field.type?.value?.let { it.startsWith("L") && it.endsWith(";") } ?: true
            }) { "$id 字段条件里的 type 需为字段类型描述符" }
            require(shape.usingFields.all { it.usingType.lowercase() in setOf("any", "read", "write") }) {
                "$id 字段条件的 usingType 只能是 any、read、write"
            }
        }
    }

    private fun parseClassShape(o: JsonObject, id: String): ClassShape {
        o.keys.forEach { key -> require(key in CLASS_SHAPE_KEYS) { "$id 类条件出现未知字段 $key" } }
        val fields = o.shapes("fields", id) { parseFieldShape(it, id) }
        return ClassShape(
                name = o.patternOrNull("name", id, MatchMode.EQUALS),
                descriptor = o.str("descriptor"),
                source = o.patternOrNull("source", id, MatchMode.EQUALS),
                superClass = o.patternOrNull("superClass", id, MatchMode.EQUALS),
                superClassShape = o.obj("superClassShape")?.let { parseClassShape(it, id) },
                interfaces = o.patterns("interfaces", id, MatchMode.EQUALS),
                interfaceShapes = o.shapes("interfaceShapes", id) { parseClassShape(it, id) },
                interfaceCount = o.rangeOrNull("interfaceCount", id),
                interfaceMode = o.setModeOr("interfaceMode", id, SetMode.CONTAINS),
                accessFlags = o.flagOrNull("accessFlags", id),
                annotations = o.annotationShapes("annotations", id),
                annotationCount = o.rangeOrNull("annotationCount", id),
                annotationMode = o.setModeOr("annotationMode", id, SetMode.CONTAINS),
                usingStrings = o.patterns("usingStrings", id, MatchMode.CONTAINS),
                fieldTypes = o.patterns("fieldTypes", id, MatchMode.EQUALS),
                fieldNames = o.patterns("fieldNames", id, MatchMode.EQUALS),
                fieldAnnotations = o.annotationShapes("fieldAnnotations", id),
                fields = fields,
                fieldMode = o.setModeOr("fieldMode", id, SetMode.CONTAINS),
                fieldCount = o.rangeOrNull("fieldCount", id),
                methods = o.shapes("methods", id) { parseMethodShape(it, id) },
                methodMode = o.setModeOr("methodMode", id, SetMode.CONTAINS),
                methodCount = o.rangeOrNull("methodCount", id),
                anyOf = o.shapes("anyOf", id) { parseClassShape(it, id) },
                noneOf = o.shapes("noneOf", id) { parseClassShape(it, id) },
                not = o.obj("not")?.let { parseClassShape(it, id) }
        ).also { shape ->
            require(shape.fieldAnnotations.isEmpty() || shape.fields.isEmpty()) {
                "$id fieldAnnotations 与 fields 都写入字段组，不能同时出现"
            }
        }
    }

    private fun parseFieldShape(o: JsonObject, id: String): FieldShape {
        o.keys.forEach { key -> require(key in FIELD_SHAPE_KEYS) { "$id 字段条件出现未知字段 $key" } }
        return FieldShape(
                name = o.patternOrNull("name", id, MatchMode.EQUALS),
                type = o.patternOrNull("type", id, MatchMode.EQUALS),
                typeShape = o.obj("typeShape")?.let { parseClassShape(it, id) },
                descriptor = o.str("descriptor"),
                declaredClass = o.patternOrNull("declaredClass", id, MatchMode.EQUALS),
                declaredClassShape = o.obj("declaredClassShape")?.let { parseClassShape(it, id) },
                accessFlags = o.flagOrNull("accessFlags", id),
                annotations = o.annotationShapes("annotations", id),
                annotationCount = o.rangeOrNull("annotationCount", id),
                annotationMode = o.setModeOr("annotationMode", id, SetMode.CONTAINS),
                readMethods = o.obj("readMethods")?.let { parseMethodGroup(it, id) },
                writeMethods = o.obj("writeMethods")?.let { parseMethodGroup(it, id) },
                allOf = o.shapes("allOf", id) { parseFieldShape(it, id) },
                anyOf = o.shapes("anyOf", id) { parseFieldShape(it, id) },
                noneOf = o.shapes("noneOf", id) { parseFieldShape(it, id) },
                not = o.obj("not")?.let { parseFieldShape(it, id) }
        ).also { shape ->
            require(shape.type?.value?.let { it.startsWith("L") && it.endsWith(";") } ?: true) {
                "$id 字段条件的 type 需为字段类型描述符"
            }
        }
    }

    private fun parseMethodGroup(o: JsonObject, id: String): MethodGroup {
        o.keys.forEach { key -> require(key in METHOD_GROUP_KEYS) { "$id 方法组出现未知字段 $key" } }
        return MethodGroup(
                methods = o.shapes("methods", id) { parseMethodShape(it, id) },
                count = o.rangeOrNull("count", id),
                mode = o.setModeOr("mode", id, SetMode.CONTAINS)
        )
    }

    private fun parseParamShape(o: JsonObject, id: String): ParamShape {
        o.keys.forEach { key -> require(key in PARAM_SHAPE_KEYS) { "$id 参数条件出现未知字段 $key" } }
        val positional = o.shapes("positional", id) { parseParameterShape(it, id) }
        val count = o.rangeOrNull("count", id)
        require(count == null || positional.size <= count.last) {
            "$id 参数条件的 positional 数量超过 count 上限"
        }
        return ParamShape(count = count, positional = positional)
    }

    private fun parseParameterShape(o: JsonObject, id: String): ParameterShape {
        o.keys.forEach { key -> require(key in PARAMETER_SHAPE_KEYS) { "$id 参数条件出现未知字段 $key" } }
        return ParameterShape(
                type = o.patternOrNull("type", id, MatchMode.EQUALS),
                typeShape = o.obj("typeShape")?.let { parseClassShape(it, id) },
                annotations = o.annotationShapes("annotations", id),
                annotationCount = o.rangeOrNull("annotationCount", id),
                annotationMode = o.setModeOr("annotationMode", id, SetMode.CONTAINS)
        )
    }

    private fun parsePattern(element: JsonElement, id: String, defaultMode: MatchMode): MatchPattern {
        (element as? JsonPrimitive)?.takeIf { it.isString }?.let {
            return MatchPattern(it.content, defaultMode)
        }
        val o = element.asObject("$id 字符串条件")
        o.keys.forEach { key -> require(key in PATTERN_KEYS) { "$id 字符串条件出现未知字段 $key" } }
        val value = o.str("value") ?: error("$id 字符串条件缺少 value")
        val mode = o.str("match")?.let {
            MatchMode.of(it) ?: error("$id 字符串条件的 match 只能是 equals/contains/startsWith/endsWith/regex")
        } ?: defaultMode
        return MatchPattern(value, mode, o.bool("ignoreCase"))
    }

    private fun parseAnnotationShape(o: JsonObject, id: String): AnnotationShape {
        o.keys.forEach { key -> require(key in ANNOTATION_KEYS) { "$id 注解条件出现未知字段 $key" } }
        val policy = o.str("policy")?.lowercase()
        require(policy == null || policy in POLICIES) { "$id policy 只能是 source、class、runtime" }
        val targets = o.strList("targetElementTypes").map { it.lowercase() }
        require(targets.all { it in TARGET_TYPES }) { "$id targetElementTypes 出现未知元素类型" }
        return AnnotationShape(
                type = o.patternOrNull("type", id, MatchMode.EQUALS),
                typeShape = o.obj("typeShape")?.let { parseClassShape(it, id) },
                policy = policy,
                targetElementTypes = targets,
                targetMode = o.setModeOr("targetMode", id, SetMode.CONTAINS),
                usingStrings = o.patterns("usingStrings", id, MatchMode.CONTAINS),
                elements = o.shapes("elements", id) { parseAnnotationElement(it, id) },
                elementMode = o.setModeOr("elementMode", id, SetMode.CONTAINS),
                elementCount = o.rangeOrNull("elementCount", id)
        )
    }

    private fun parseAnnotationElement(o: JsonObject, id: String): AnnotationElementShape {
        o.keys.forEach { key -> require(key in ANNOTATION_ELEMENT_KEYS) { "$id 注解元素出现未知字段 $key" } }
        return AnnotationElementShape(
                name = o.patternOrNull("name", id, MatchMode.EQUALS),
                value = o.obj("value")?.let { parseAnnotationValue(it, id) }
        )
    }

    private fun parseAnnotationValue(o: JsonObject, id: String): AnnotationValueShape {
        o.keys.forEach { key -> require(key in ANNOTATION_VALUE_KEYS) { "$id 注解元素值出现未知字段 $key" } }
        val kind = o.str("kind")?.lowercase() ?: error("$id 注解元素值缺少 kind")
        require(kind in VALUE_KINDS) { "$id 注解元素值 kind 不支持：$kind" }
        val value = AnnotationValueShape(
                kind = kind,
                text = o.str("text"),
                textMode = o.matchModeOr("textMode", id, MatchMode.EQUALS),
                textIgnoreCase = o.bool("textIgnoreCase"),
                number = o.primitive("number")?.content?.toDoubleOrNull(),
                flag = o.primitive("flag")?.booleanOrNull,
                methodValue = o.obj("methodValue")?.let { parseMethodRef(it, id) },
                enumValue = o.obj("enumValue")?.let { parseFieldShape(it, id) },
                annotationValue = o.obj("annotationValue")?.let { parseAnnotationShape(it, id) },
                values = o.shapes("values", id) { parseAnnotationValue(it, id) },
                valueCount = o.rangeOrNull("valueCount", id),
                valueMode = o.setModeOr("valueMode", id, SetMode.CONTAINS)
        )
        when (kind) {
            "byte", "short", "int", "long", "float", "double", "number" ->
                require(value.number != null) { "$id 注解元素值 $kind 需要 number" }
            "bool" -> require(value.flag != null) { "$id 注解元素值 bool 需要 flag" }
            "string", "class" ->
                require(!value.text.isNullOrEmpty()) { "$id 注解元素值 $kind 需要 text" }
            "method" -> require(value.methodValue != null) { "$id 注解元素值 method 需要 methodValue" }
            "enum" -> require(value.enumValue != null) { "$id 注解元素值 enum 需要 enumValue" }
            "annotation" -> require(value.annotationValue != null) {
                "$id 注解元素值 annotation 需要 annotationValue"
            }
            "array" -> {
                require(value.values.isNotEmpty() || value.valueCount != null) {
                    "$id 注解元素值 array 需要 values 或 valueCount"
                }
                require(value.values.none { it.kind == "array" }) { "$id 注解数组值不支持嵌套数组" }
            }
        }
        return value
    }

    private fun parseDerive(o: JsonObject, id: String): DeriveSpec {
        o.keys.forEach { key -> require(key in DERIVE_KEYS) { "$id 派生条件出现未知字段 $key" } }
        val from = o.str("from")?.takeIf { it.isNotBlank() } ?: error("$id 派生条件缺少 from")
        val use = o.str("use") ?: error("$id 派生条件缺少 use")
        require(use in DERIVE_USES) { "$id 派生条件 use 只能是 ${DERIVE_USES.joinToString("、")}" }
        require(from != id) { "$id 派生条件不能指向自己" }
        return DeriveSpec(
                from = from,
                use = use,
                paramCount = o.int("paramCount"),
                returnType = o.str("returnType"),
                invokeParamCount = o.int("invokeParamCount"),
                invokeReturnType = o.str("invokeReturnType")
        )
    }

    private fun parseMethodRef(element: JsonElement, id: String): MethodRef {
        (element as? JsonPrimitive)?.takeIf { it.isString }?.let { return MethodRef(descriptor = it.content) }
        val o = element.asObject("$id 调用条件")
        o.keys.forEach { key -> require(key in METHOD_REF_KEYS) { "$id 调用条件出现未知字段 $key" } }
        return MethodRef(
                descriptor = o.str("descriptor"),
                declaredClass = o.patternOrNull("declaredClass", id, MatchMode.EQUALS),
                declaredClassShape = o.obj("declaredClassShape")?.let { parseClassShape(it, id) },
                name = o.patternOrNull("name", id, MatchMode.EQUALS),
                paramCount = o.int("paramCount"),
                returnType = o.patternOrNull("returnType", id, MatchMode.EQUALS),
                returnTypeShape = o.obj("returnTypeShape")?.let { parseClassShape(it, id) }
        )
    }

    private fun parseUsingField(element: JsonElement, id: String): UsingFieldPattern {
        (element as? JsonPrimitive)?.takeIf { it.isString }?.let {
            return UsingFieldPattern(type = MatchPattern(it.content, MatchMode.EQUALS))
        }
        val o = element.asObject("$id 字段条件")
        o.keys.forEach { key -> require(key in FIELD_PATTERN_KEYS) { "$id 字段条件出现未知字段 $key" } }
        return UsingFieldPattern(
                type = o.patternOrNull("type", id, MatchMode.EQUALS),
                typeShape = o.obj("typeShape")?.let { parseClassShape(it, id) },
                name = o.patternOrNull("name", id, MatchMode.EQUALS),
                declaredClass = o.patternOrNull("declaredClass", id, MatchMode.EQUALS),
                declaredClassShape = o.obj("declaredClassShape")?.let { parseClassShape(it, id) },
                accessFlags = o.flagOrNull("accessFlags", id),
                annotations = o.annotationShapes("annotations", id),
                annotationCount = o.rangeOrNull("annotationCount", id),
                annotationMode = o.setModeOr("annotationMode", id, SetMode.CONTAINS),
                readMethods = o.obj("readMethods")?.let { parseMethodGroup(it, id) },
                writeMethods = o.obj("writeMethods")?.let { parseMethodGroup(it, id) },
                usingType = o.str("usingType") ?: "any"
        )
    }

    private fun JsonObject.setModeOr(key: String, id: String, default: SetMode): SetMode {
        val raw = str(key) ?: return default
        return SetMode.of(raw) ?: error("$id $key 只能是 contains、equals")
    }

    private fun JsonObject.matchModeOr(key: String, id: String, default: MatchMode): MatchMode {
        val raw = str(key) ?: return default
        return MatchMode.of(raw)
                ?: error("$id $key 只能是 equals、contains、startsWith、endsWith")
    }

    private fun JsonObject.groups(key: String, ownerId: String): List<AnchorRule> {
        val array = array(key) ?: return emptyList()
        return List(array.size) { index ->
            parseRule(array[index].asObject("$ownerId.$key[$index]"), "$ownerId/$key$index", top = false)
        }
    }

    private fun <T> JsonObject.shapes(key: String, id: String, parse: (JsonObject) -> T): List<T> {
        val array = array(key) ?: return emptyList()
        return List(array.size) { index ->
            parse(array[index].asObject("$id.$key[$index]"))
        }
    }

    private fun JsonObject.patternOrNull(key: String, id: String, defaultMode: MatchMode): MatchPattern? =
            this[key]?.let { parsePattern(it, id, defaultMode) }

    private fun JsonObject.patterns(key: String, id: String, defaultMode: MatchMode): List<MatchPattern> =
            elements(key).map { parsePattern(it, id, defaultMode) }

    private fun JsonObject.fieldPatterns(key: String, id: String): List<UsingFieldPattern> =
            elements(key).map { parseUsingField(it, id) }

    private fun JsonObject.methodRefs(key: String, id: String): List<MethodRef> =
            elements(key).map { parseMethodRef(it, id) }

    private fun JsonObject.flagOrNull(key: String, id: String): AccessFlag? {
        val element = this[key] ?: return null
        (element as? JsonPrimitive)?.takeIf { it.isString }?.let {
            it.intOrNull ?: error("$id accessFlags 需为整数或 {mask, contains}")
            return AccessFlag(it.intOrNull!!)
        }
        (element as? JsonPrimitive)?.intOrNull?.let { return AccessFlag(it) }
        val o = element.asObject("$id 访问标志")
        o.keys.forEach { key2 -> require(key2 in ACCESS_FLAG_KEYS) { "$id 访问标志出现未知字段 $key2" } }
        val mask = o.int("mask") ?: error("$id 访问标志缺少 mask")
        return AccessFlag(mask, o.bool("contains"))
    }

    private fun JsonObject.rangeOrNull(key: String, id: String): IntRange? {
        val element = this[key] ?: return null
        (element as? JsonPrimitive)?.intOrNull?.let { return it..it }
        val array = element as? JsonArray ?: error("$id $key 需为整数或 [min, max]")
        require(array.size == 2) { "$id $key 需为 [min, max]" }
        val min = (array[0] as? JsonPrimitive)?.intOrNull ?: error("$id $key 下限不是整数")
        val max = (array[1] as? JsonPrimitive)?.intOrNull ?: error("$id $key 上限不是整数")
        require(min <= max) { "$id $key 区间颠倒" }
        return min..max
    }

    private fun JsonObject.elements(key: String): List<JsonElement> {
        val element = this[key] ?: return emptyList()
        return (element as? JsonArray)?.toList() ?: listOf(element)
    }

    private fun JsonElement.asObject(what: String): JsonObject = this as? JsonObject ?: error("$what 不是 JSON 对象")

    private fun JsonObject.primitive(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)

    private fun JsonObject.obj(key: String): JsonObject? =
            this[key]?.let { it as? JsonObject ?: error("$key 需为对象") }

    private fun JsonObject.str(key: String): String? =
            this[key]?.let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: error("$key 需为字符串") }

    private fun JsonObject.int(key: String): Int? =
            this[key]?.let { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull ?: error("$key 需为整数") }

    private fun JsonObject.bool(key: String): Boolean =
            this[key]?.let { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.booleanOrNull ?: error("$key 需为布尔值") } ?: false

    private fun JsonObject.array(key: String): JsonArray? =
            this[key]?.let { it as? JsonArray ?: error("$key 需为数组") }

    private fun JsonObject.strList(key: String): List<String> =
            array(key)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: error("$key 元素需为字符串") }
                    ?: emptyList()

    private fun JsonObject.intList(key: String): List<Int> =
            array(key)?.map { (it as? JsonPrimitive)?.takeUnless { p -> p.isString }?.intOrNull ?: error("$key 元素需为整数") } ?: emptyList()

    private fun JsonObject.numberPatterns(key: String, id: String): List<NumberPattern> {
        val array = array(key) ?: return emptyList()
        return array.map { item ->
            (item as? JsonPrimitive)?.takeIf { it.isString }?.let {
                return@map NumberPattern(it.content.toLongOrNull() ?: error("$id $key 里的数字不是整数"))
            }
            (item as? JsonPrimitive)?.content?.toLongOrNull()?.let { return@map NumberPattern(it) }
            val o = item.asObject("$id 数字条件")
            o.keys.forEach { k -> require(k in NUMBER_PATTERN_KEYS) { "$id 数字条件出现未知字段 $k" } }
            val value = o.primitive("value")?.content?.toLongOrNull()
                    ?: error("$id 数字条件缺少 value")
            val type = o.str("type")
            require(type == null || type.lowercase() in NUMBER_TYPES) {
                "$id 数字条件的 type 只能是 byte、short、int、long、float、double"
            }
            NumberPattern(value, type?.lowercase())
        }
    }

    private fun JsonObject.annotationShapes(key: String, id: String): List<AnnotationShape> =
            elements(key).map { element ->
                (element as? JsonPrimitive)?.takeIf { it.isString }?.let {
                    return@map AnnotationShape.ofType(MatchPattern(it.content))
                }
                parseAnnotationShape(element.asObject("$id 注解条件"), id)
            }
}
