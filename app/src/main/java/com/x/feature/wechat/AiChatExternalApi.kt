package com.x.feature.wechat

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder

/** 智能对话的通用外部 API 接口，命中关键词时直接请求并返回解析结果。 */
internal data class AiChatExternalApi(
        val name: String,
        val enabled: Boolean = true,
        val keywords: String,
        val url: String,
        val field: String = "",
        val limit: Int = 8
)

internal object AiChatExternalApiSupport {
    const val MAX_COUNT = 20
    const val MAX_TEXT = 100_000
    const val MAX_RESULT = 3_000

    fun parse(raw: JSONArray): List<AiChatExternalApi> {
        val result = ArrayList<AiChatExternalApi>(raw.length())
        for (index in 0 until raw.length()) {
            val item = raw.optJSONObject(index) ?: continue
            val api = AiChatExternalApi(
                    name = item.optString("name").trim().take(64),
                    enabled = item.optBoolean("enabled", true),
                    keywords = item.optString("keywords").trim(),
                    url = item.optString("url").trim(),
                    field = item.optString("field").trim(),
                    limit = item.optInt("limit", 8).coerceIn(1, 50)
            )
            require(api.name.isNotBlank()) { "接口名称不能为空" }
            require(api.keywords.isNotBlank()) { "接口触发关键词不能为空" }
            require(api.url.isNotBlank()) { "接口地址不能为空" }
            require(api.url.length <= 5000) { "接口地址过长" }
            require(api.field.length <= 5000) { "接口字段路径过长" }
            result += api
        }
        return result.take(MAX_COUNT)
    }

    fun jsonArray(apis: List<AiChatExternalApi>): JSONArray = JSONArray().apply {
        apis.forEach { api ->
            put(JSONObject()
                    .put("name", api.name)
                    .put("enabled", api.enabled)
                    .put("keywords", api.keywords)
                    .put("url", api.url)
                    .put("field", api.field)
                    .put("limit", api.limit))
        }
    }

    fun matches(api: AiChatExternalApi, text: String): Boolean =
            api.enabled && api.keywords.split(Regex("\\s+")).filter(String::isNotBlank)
                    .all { keyword -> text.contains(keyword, ignoreCase = true) }

    fun template(value: String, query: String): String {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name()).replace("+", "%20")
        return value.replace("\\{\\{query}}", encoded)
    }

    fun request(api: AiChatExternalApi, query: String): String {
        val uri = java.net.URI(template(api.url, query))
        require(uri.scheme in setOf("https", "http") && uri.host.isNotBlank()) { "接口地址无效" }
        val connection = (java.net.URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(MAX_TEXT) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("接口 HTTP $code：${text.take(180)}")
            return runCatching { extract(text, api) }.getOrDefault(text.take(MAX_RESULT))
        } finally {
            connection.disconnect()
        }
    }

    fun extract(body: String, api: AiChatExternalApi): String = try {
        val root = JSONObject(body)
        val source = root.optJSONObject("data") ?: root
        val value = if (api.field.isBlank()) source
        else JSONPath.read(root, api.field) ?: JSONPath.read(source, api.field) ?: return ""
        render(value, api.limit)
    } catch (_: Exception) { body.take(MAX_RESULT) }

    /** 把纯文本或 JSON 数组文本渲染成可读条目，便于在提示词里直接引用。 */
    fun format(value: String, api: AiChatExternalApi): String =
            runCatching { JSONArray(value) }.map { render(it, api.limit) }
                    .getOrElse { value.take(MAX_RESULT) }

    private val TEXT_KEYS = listOf("title", "name", "text", "content", "value",
            "message", "msg", "desc", "description", "summary")

    private fun render(value: Any?, limit: Int): String = when (value) {
        is JSONArray -> (0 until value.length()).map { renderItem(value.opt(it)) }
                .filter(String::isNotBlank).take(limit).joinToString("\n").take(MAX_RESULT)
        is JSONObject -> renderItem(value)
        null, JSONObject.NULL -> ""
        else -> value.toString().take(MAX_RESULT)
    }

    private fun renderItem(value: Any?): String = when (value) {
        is JSONObject -> TEXT_KEYS.firstNotNullOfOrNull { key ->
            value.optString(key).takeIf(String::isNotBlank)
        } ?: renderObject(value)
        is JSONArray -> render(value, Int.MAX_VALUE)
        null, JSONObject.NULL -> ""
        else -> value.toString()
    }

    private fun renderObject(value: JSONObject): String =
            value.keys().asSequence().mapNotNull { key ->
                renderItem(value.opt(key)).takeIf(String::isNotBlank)?.let { "$key: $it" }
            }.joinToString("\n").take(MAX_RESULT)

    fun objectJson(api: AiChatExternalApi): JSONObject = JSONObject()
            .put("name", api.name)
            .put("enabled", api.enabled)
            .put("keywords", api.keywords)
            .put("url", api.url)
            .put("field", api.field)
            .put("limit", api.limit)
}

private object JSONPath {
    fun read(value: Any?, path: String): Any? {
        var current = value
        for (raw in path.split('.').filter(String::isNotBlank)) {
            val name = raw.substringBefore('[').trim()
            val index = raw.substringAfter('[', "").substringBefore(']')
            current = when (val item = current) {
                is JSONObject -> item.opt(name)
                is JSONArray -> item.opt(name.toIntOrNull() ?: 0)
                else -> null
            }
            if (index.isNotBlank()) current = (current as? JSONArray)?.opt(index.toIntOrNull() ?: 0)
            current ?: return null
        }
        return current
    }
}
