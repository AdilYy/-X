package com.x.ai

import com.x.api.*
import com.x.core.XLog
import kotlinx.serialization.json.*
import java.util.concurrent.CancellationException

/** 模型可调用的本地工具及标准函数声明。 */
internal class AiToolRegistry {
    private data class Tool(val name: String, val description: String, val parameters: JsonObject,
                            val execute: (JsonObject) -> String, val parallel: Boolean, val media: Boolean, val once: Boolean)
    private val tools = LinkedHashMap<String, Tool>()
    val isEmpty: Boolean get() = tools.isEmpty()

    fun add(name: String, description: String, parameters: JsonObject, parallel: Boolean = false,
            media: Boolean = false, once: Boolean = false, execute: (JsonObject) -> String) {
        require(name.matches(Regex("[a-zA-Z0-9_-]{1,64}")) && name !in tools) { "工具名称无效或重复" }
        tools[name] = Tool(name, description, parameters, execute, parallel, media, once)
    }

    fun isParallel(name: String): Boolean = tools[name]?.parallel == true
    fun isMedia(name: String): Boolean = tools[name]?.media == true
    fun isOnce(name: String): Boolean = tools[name]?.once == true

    /** consume：已经调用过一次的工具，后续轮次不再暴露，避免模型重复执行。 */
    fun schema(format: AiFormat, consume: Set<String> = emptySet()): JsonArray = buildJsonArray {
        tools.values.forEach { tool ->
            if (tool.name in consume) return@forEach
            val function = buildJsonObject {
                put("name", tool.name); put("description", tool.description); put("parameters", tool.parameters); put("strict", false)
            }
            add(if (format == AiFormat.CHAT) buildJsonObject { put("type", "function"); put("function", function) }
                else JsonObject(function + ("type" to JsonPrimitive("function"))))
        }
    }

    fun run(name: String, arguments: String): String = try {
        XLog.trace("X/AI", "工具调用 name=$name args=${AiToolLog.arguments(arguments)}")
        val tool = tools[name] ?: error("工具未启用或已不存在：$name")
        val args = Json.parseToJsonElement(arguments.ifBlank { "{}" }) as? JsonObject ?: error("工具参数需要 JSON 对象")
        val result = tool.execute(args)
        XLog.trace("X/AI", "工具完成 name=$name resultChars=${result.length}")
        result
    } catch (error: CancellationException) { throw error }
    catch (error: Exception) {
        val message = error.message.orEmpty().replace(Regex("https?://\\S+"), "[接口地址]").take(300)
                .ifBlank { "工具执行失败，请核对参数或服务状态" }
        XLog.trace("X/AI", "工具失败 name=$name error=${AiToolLog.redact(message).take(160)}")
        errorResult(message)
    }

    companion object {
        /** 接口工具的固定前缀，用于识别只需执行一次的通用接口。 */
        const val API_TOOL_PREFIX = "api_"

        fun errorResult(message: String): String = buildJsonObject {
            put("ok", false); put("error", message)
        }.toString()

        fun objectSchema(properties: Map<String, JsonElement>, required: List<String> = properties.keys.toList()): JsonObject = buildJsonObject {
            put("type", "object"); put("properties", JsonObject(properties))
            put("required", JsonArray(required.map(::JsonPrimitive))); put("additionalProperties", false)
        }

        fun string(description: String): JsonObject = buildJsonObject { put("type", "string"); put("description", description) }

        fun apiName(profile: ApiProfile): String = API_TOOL_PREFIX + java.security.MessageDigest.getInstance("SHA-256")
                .digest(profile.id.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

        fun apiSchema(profile: ApiProfile): JsonObject {
            val fields = profile.parameters.filter { it.source == ApiSource.INPUT && !it.secret }
            val properties = fields.mapIndexed { index, field -> "p$index" to buildJsonObject {
                put("description", apiFieldDescription(field))
                when (field.type) {
                    ApiType.TEXT -> put("type", "string")
                    ApiType.INTEGER -> put("type", "integer")
                    ApiType.DECIMAL -> put("type", "number")
                    ApiType.BOOLEAN -> put("type", "boolean")
                    ApiType.JSON -> put("type", buildJsonArray { add("object"); add("array") })
                }
                if (field.choices.isNotEmpty()) put("enum", JsonArray(field.choices.map { field.parsed(it.value) }))
            } }.toMap()
            val required = fields.withIndex().filter { (_, field) -> field.value.isEmpty() }.map { "p${it.index}" }
            return objectSchema(properties, required)
        }

        private fun apiFieldDescription(field: ApiParameter): String = buildString {
            append(field.name)
            append("（").append(field.type.title).append("，").append(field.location.title).append("）")
            if (field.choices.isNotEmpty()) {
                append("；可选值：")
                append(field.choices.joinToString("/") { choice ->
                    if (choice.label == choice.value) choice.value else "${choice.value}（${choice.label}）"
                }.take(240))
            }
            if (field.value.isEmpty()) append("；必填") else append("；可省略，省略时使用接口配置的默认值")
        }.take(400)

        fun apiInputs(profile: ApiProfile, args: JsonObject): Map<String, String> {
            val fields = profile.parameters.filter { it.source == ApiSource.INPUT && !it.secret }
            require(args.keys.all { key -> fields.indices.any { key == "p$it" } }) { "工具参数不存在" }
            val result = LinkedHashMap<String, String>()
            fields.forEachIndexed { index, field ->
                val value = args["p$index"]?.takeUnless { it == JsonNull }
                if (value == null) {
                    require(field.value.isNotEmpty()) { "缺少必填参数：${field.name}" }
                    return@forEachIndexed
                }
                val raw = if (value is JsonPrimitive && value.isString) value.content else value.toString()
                if (field.value.isEmpty()) require(raw.isNotBlank()) { "缺少必填参数：${field.name}" }
                field.parsed(raw)
                result[field.id] = raw
            }
            return result
        }
    }
}

/** 工具参数与错误摘要：隐藏敏感字段，截断长文本，避免日志记录密钥或完整隐私内容。 */
internal object AiToolLog {
    private val sensitiveKey = Regex("(?i)(key|token|secret|password|passwd|auth|sign|cookie|credential)")
    private val bearer = Regex("(?i)bearer\\s+\\S+")
    private val secretKeyPattern = Regex("(?i)(api[_ -]?key|access[_ -]?token|token|secret|key)(\\s*[:=]\\s*)[^\\s,;]+")
    private val skPattern = Regex("(?i)sk-[a-z0-9_-]{8,}")
    private val urlPattern = Regex("https?://\\S+")
    private val controlPattern = Regex("[\\r\\n\\t\\u0000-\\u001f]+")

    fun arguments(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return "{}"
        val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        if (obj == null) return "非对象(${redact(text).take(48)})"
        val summary = obj.entries.joinToString(", ") { (key, value) ->
            val name = clean(key).take(24).ifEmpty { "?" }
            val shown = if (sensitiveKey.containsMatchIn(key)) "[已隐藏]" else summarize(value, 24)
            "$name=$shown"
        }
        return if (summary.length <= 200) summary else summary.take(199) + "…"
    }

    private fun summarize(value: JsonElement, limit: Int): String {
        val raw = when (value) {
            is JsonPrimitive -> if (value.isString) value.content else value.toString()
            is JsonObject -> "对象(${value.size}项)"
            is JsonArray -> "数组(${value.size}项)"
        }
        val safe = clean(redact(raw))
        return if (safe.length <= limit) "\"$safe\"" else "\"${safe.take(limit)}…\"(${raw.length}字)"
    }

    fun redact(value: String): String = value
            .replace(bearer, "Bearer [已隐藏]")
            .replace(secretKeyPattern) { match -> "${match.groupValues[1]}${match.groupValues[2]}[已隐藏]" }
            .replace(skPattern, "[已隐藏]")
            .replace(urlPattern, "[接口地址]")

    private fun clean(value: String): String = controlPattern.replace(value.replace("\"", "'"), " ")
}
