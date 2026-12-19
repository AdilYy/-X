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
        val method: String = "GET",
        val headers: String = "",
        val apiKey: String = "",
        val body: String = "",
        val path: String = "",
        val key: String = "",
        val arrayPath: String = "",
        val separator: String = "\n",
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
                    method = if (item.optString("method").uppercase() == "POST") "POST" else "GET",
                    headers = item.optString("headers"),
                    apiKey = item.optString("apiKey"),
                    body = item.optString("body"),
                    path = item.optString("path").trim().take(5000),
                    key = item.optString("key").trim().take(64),
                    arrayPath = item.optString("arrayPath").trim().take(5000),
                    separator = item.optString("separator").take(16),
                    limit = item.optInt("limit", 8).coerceIn(1, 50)
            )
            require(api.name.isNotBlank()) { "接口名称不能为空" }
            require(api.keywords.isNotBlank()) { "接口触发关键词不能为空" }
            require(api.url.isNotBlank()) { "接口地址不能为空" }
            require(api.headers.length <= MAX_TEXT) { "接口请求头过长" }
            require(api.body.length <= MAX_TEXT) { "接口请求体过长" }
            require(api.method.isNotBlank()) { "接口方法不能为空" }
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
                    .put("method", api.method)
                    .put("headers", api.headers)
                    .put("apiKey", api.apiKey)
                    .put("body", api.body)
                    .put("path", api.path)
                    .put("key", api.key)
                    .put("arrayPath", api.arrayPath)
                    .put("separator", api.separator)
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
        val headers = parseHeaders(api.headers)
        var apiKey = api.apiKey
        if (apiKey.contains("{{query}}")) apiKey = template(apiKey, query)
        if (apiKey.contains("{{apiKey}}")) apiKey = apiKey.replace("\\{\\{apiKey}}",
                AiChatRuntime.currentApiKey())
        if (apiKey.isNotBlank()) headers["Authorization"] = "Bearer $apiKey"

        val uri = java.net.URI(template(api.url, query))
        require(uri.scheme in setOf("https", "http") && uri.host.isNotBlank()) { "接口地址无效" }
        val connection = (java.net.URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            requestMethod = api.method
            connectTimeout = 8_000
            readTimeout = 15_000
            doOutput = api.method == "POST"
            setRequestProperty("Accept", "application/json")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            if (api.method == "POST") {
                val payload = template(api.body, query)
                val body = payload.toByteArray(Charsets.UTF_8).take(MAX_TEXT).toByteArray()
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(MAX_TEXT) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("接口 HTTP $code：${text.take(180)}")
            return extract(text, api)
        } finally {
            connection.disconnect()
        }
    }

    fun extract(body: String, api: AiChatExternalApi): String = try {
        val root = JSONObject(body)
        var value: Any? = root
        val path = api.path
        if (path.isNotBlank()) path.split('/').filter(String::isNotBlank).forEach { segment ->
            val clean = segment.trimEnd(']')
            val index = clean.removePrefix("[").toIntOrNull()
            value = if (value is JSONArray) value.optJSONObject(index ?: 0) else
                when (val item = value) {
                    is JSONObject -> item.opt(clean)
                    else -> null
                }
            value ?: return ""
        }
        if (api.arrayPath.isNotBlank()) value = JSONPath.read(value, api.arrayPath) ?: value
        format(value?.toString().orEmpty(), api)
    } catch (_: Exception) { body.take(MAX_RESULT) }

    fun format(value: String, api: AiChatExternalApi): String {
        if (api.key.isBlank()) return value.take(MAX_RESULT)
        val array = JSONArray(value)
        val rows = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index)
            val text = if (item != null) item.optString(api.key)
                    .ifBlank { item.opt(api.key)?.toString().orEmpty() }
            else array.optString(index)
            text.ifBlank { array.optString(index) }
        }.filter(String::isNotBlank).take(api.limit)
        return rows.joinToString(api.separator).take(MAX_RESULT)
    }

    fun objectJson(api: AiChatExternalApi): JSONObject = JSONObject()
            .put("name", api.name)
            .put("enabled", api.enabled)
            .put("keywords", api.keywords)
            .put("url", api.url)
            .put("method", api.method)
            .put("headers", api.headers)
            .put("apiKey", api.apiKey)
            .put("body", api.body)
            .put("path", api.path)
            .put("key", api.key)
            .put("arrayPath", api.arrayPath)
            .put("separator", api.separator)
            .put("limit", api.limit)

    private fun parseHeaders(raw: String): MutableMap<String, String> {
        val result = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val parts = line.split(':', limit = 2)
            if (parts.size == 2) result[parts[0].trim()] = template(parts[1].trim(), "")
        }
        return result
    }
}

private object JSONPath {
    fun read(value: Any?, path: String): Any? {
        var current = value
        path.split('.').filter(String::isNotBlank).forEach { segment ->
            val name = segment.substringBefore('[').trim()
            val index = segment.substringAfter("[").substringBefore("]")
            current = if (index.isNotBlank()) {
                current?.let { item ->
                    if (item is JSONArray) item.optJSONObject(index.toIntOrNull() ?: 0) else null
                } ?: return null
            } else {
                when (val item = current) {
                    is JSONObject -> item.opt(name)
                    is JSONArray -> item.optJSONObject(name.toIntOrNull() ?: 0)
                    else -> null
                }
            }
            current ?: return null
        }
        return current
    }
}

/** 保存外部接口执行时所需的当前 API Key。 */
internal object AiChatRuntime {
    @Volatile private var apiKey: String = ""
    fun bind(key: String) {
        apiKey = key
    }

    fun currentApiKey(): String = apiKey
}
