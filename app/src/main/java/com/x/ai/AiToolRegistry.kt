package com.x.ai

import com.x.api.*
import kotlinx.serialization.json.*
import java.util.concurrent.CancellationException

/** 模型可调用的本地工具及标准函数声明。 */
internal class AiToolRegistry {
    private data class Tool(val name: String, val description: String, val parameters: JsonObject, val execute: (JsonObject) -> String)
    private val tools = LinkedHashMap<String, Tool>()
    val isEmpty: Boolean get() = tools.isEmpty()

    fun add(name: String, description: String, parameters: JsonObject, execute: (JsonObject) -> String) {
        require(name.matches(Regex("[a-zA-Z0-9_-]{1,64}")) && name !in tools) { "工具名称无效或重复" }
        tools[name] = Tool(name, description, parameters, execute)
    }

    /** consume：已经调用过一次的接口工具，后续轮次不再暴露，避免模型重复执行。 */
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
        val tool = tools[name] ?: error("工具未启用或已不存在：$name")
        val args = Json.parseToJsonElement(arguments.ifBlank { "{}" }) as? JsonObject ?: error("工具参数需要 JSON 对象")
        tool.execute(args)
    } catch (error: CancellationException) { throw error }
    catch (error: Exception) { buildJsonObject {
        put("ok", false); put("error", error.message.orEmpty().replace(Regex("https?://\\S+"), "[接口地址]").take(300)
                .ifBlank { "工具执行失败，请核对参数或服务状态" })
    }.toString() }

    companion object {
        /** 接口工具的固定前缀，用于识别只需执行一次的通用接口。 */
        const val API_TOOL_PREFIX = "api_"

        fun objectSchema(properties: Map<String, JsonElement>, required: List<String> = properties.keys.toList()): JsonObject = buildJsonObject {
            put("type", "object"); put("properties", JsonObject(properties))
            put("required", JsonArray(required.map(::JsonPrimitive))); put("additionalProperties", false)
        }

        fun string(description: String): JsonObject = buildJsonObject { put("type", "string"); put("description", description) }

        fun apiName(profile: ApiProfile): String = API_TOOL_PREFIX + java.security.MessageDigest.getInstance("SHA-256")
                .digest(profile.id.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

        fun apiSchema(profile: ApiProfile): JsonObject = objectSchema(profile.parameters.filter { it.source == ApiSource.INPUT && !it.secret }
                .mapIndexed { index, field -> "p$index" to buildJsonObject {
                    put("description", field.name)
                    when (field.type) {
                        ApiType.TEXT -> put("type", "string")
                        ApiType.INTEGER -> put("type", "integer")
                        ApiType.DECIMAL -> put("type", "number")
                        ApiType.BOOLEAN -> put("type", "boolean")
                        ApiType.JSON -> put("type", buildJsonArray { add("object"); add("array") })
                    }
                    if (field.choices.isNotEmpty()) put("enum", JsonArray(field.choices.map { field.parsed(it.value) }))
                } }.toMap(), emptyList())

        fun apiInputs(profile: ApiProfile, args: JsonObject): Map<String, String> {
            val fields = profile.parameters.filter { it.source == ApiSource.INPUT && !it.secret }
            require(args.keys.all { key -> fields.indices.any { key == "p$it" } }) { "工具参数不存在" }
            return fields.mapIndexedNotNull { index, field ->
                val value = args["p$index"]?.takeUnless { it == JsonNull } ?: return@mapIndexedNotNull null
                val raw = if (value is JsonPrimitive && value.isString) value.content else value.toString()
                field.parsed(raw)
                field.id to raw
            }.toMap()
        }
    }
}
