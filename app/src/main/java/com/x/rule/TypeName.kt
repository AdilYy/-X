package com.x.rule

private val PRIMITIVE_TYPES = mapOf(
        "V" to "void", "Z" to "boolean", "B" to "byte", "C" to "char",
        "S" to "short", "I" to "int", "J" to "long", "F" to "float", "D" to "double"
)

/** 规则中的DEX类型描述符和Java类型名的统一写法。 */
internal fun normalizedTypeName(raw: String): String {
    var body = raw.trim()
    var dimensions = 0
    while (body.startsWith("[")) {
        dimensions++
        body = body.substring(1)
    }
    val base = when {
        body.length == 1 -> PRIMITIVE_TYPES[body] ?: body
        body.length > 2 && body.startsWith("L") && body.endsWith(";") ->
            body.substring(1, body.length - 1).replace('/', '.')
        else -> body
    }
    return base + "[]".repeat(dimensions)
}
