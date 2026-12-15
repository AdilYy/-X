package com.x.ai

import kotlinx.serialization.json.*
import java.io.BufferedReader

/** SSE 完整响应与分片函数参数的合并；onDelta 收到当前响应已累计的正文。 */
internal object AiStreamResponse {
    fun read(reader: BufferedReader, format: AiFormat, onDelta: ((String) -> Unit)? = null,
             check: () -> Unit): JsonObject {
        var terminal: JsonObject? = null
        var finished = false
        var usage: JsonElement? = null
        var finish: JsonElement? = null
        val content = StringBuilder()
        val streamed = StringBuilder()
        val messageFields = LinkedHashMap<String, JsonElement>()
        val calls = sortedMapOf<Int, MutableMap<String, JsonElement>>()
        val data = ArrayList<String>()
        fun event() {
            if (data.isEmpty()) return
            val text = data.joinToString("\n"); data.clear()
            if (text == "[DONE]") { finished = true; return }
            val root = Json.parseToJsonElement(text) as? JsonObject ?: error("流式响应格式无效")
            if (root["error"] != null) error("流式服务返回错误")
            if (format == AiFormat.RESPONSES) {
                val type = (root["type"] as? JsonPrimitive)?.contentOrNull
                if (type == "response.output_text.delta") {
                    (root["delta"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty)?.let { delta ->
                        streamed.append(delta)
                        onDelta?.invoke(streamed.toString())
                    }
                }
                if (type in setOf("response.completed", "response.incomplete", "response.failed")) {
                    terminal = root["response"] as? JsonObject; finished = true
                }
                if (type == "error") error("流式服务返回错误")
            } else {
                root["usage"]?.takeUnless { it == JsonNull }?.let { usage = it }
                val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return
                choice["finish_reason"]?.takeUnless { it == JsonNull }?.let { finish = it }
                val delta = choice["delta"] as? JsonObject ?: return
                (delta["content"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty)?.let { delta ->
                    content.append(delta)
                    onDelta?.invoke(content.toString())
                }
                delta.filterKeys { it !in setOf("content", "role", "tool_calls") }.forEach { (key, value) ->
                    if (value is JsonPrimitive && value.isString) {
                        messageFields[key] = JsonPrimitive((messageFields[key] as? JsonPrimitive)?.contentOrNull.orEmpty() + value.content)
                    } else messageFields[key] = value
                }
                (delta["tool_calls"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { part ->
                    val index = (part["index"] as? JsonPrimitive)?.intOrNull ?: error("流式工具缺少索引")
                    val call = calls.getOrPut(index) { LinkedHashMap() }
                    for (key in listOf("id", "type")) part[key]?.let { call[key] = it }
                    val old = (call["function"] as? JsonObject).orEmpty().toMutableMap()
                    (part["function"] as? JsonObject).orEmpty().forEach { (key, value) ->
                        val previous = (old[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        old[key] = JsonPrimitive(previous + (value as? JsonPrimitive)?.contentOrNull.orEmpty())
                    }
                    call["function"] = JsonObject(old)
                }
            }
        }
        while (true) {
            check()
            val line = reader.readLine() ?: break
            if (line.isEmpty()) event() else if (line.startsWith("data:")) data.add(line.drop(5).trimStart())
            if (finished) break
        }
        event()
        if (format == AiFormat.RESPONSES) return requireNotNull(terminal) { "流式响应提前结束，未收到完成事件" }
        require(finished && finish != null) { "流式响应提前结束，未收到完成标记" }
        return buildJsonObject {
            usage?.let { put("usage", it) }
            put("choices", buildJsonArray { add(buildJsonObject {
                put("finish_reason", finish)
                put("message", buildJsonObject {
                    messageFields.forEach { (key, value) -> put(key, value) }
                    put("role", "assistant"); put("content", content.toString())
                    if (calls.isNotEmpty()) put("tool_calls", JsonArray(calls.values.map(::JsonObject)))
                })
            }) })
        }
    }
}
