package com.x.feature.wechat

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 60s 开放接口的轻量客户端，用于在智能对话内直接取回结构化数据。 */
internal object SixtySecondsApi {
    const val DEFAULT_BASE = "https://60s.viki.moe/v2"
    private val AVAILABLE_HOSTS = listOf(
            "https://60s.viki.moe/v2",
            "https://60s.okbaike.com/v2",
            "https://60s.7se.cn/v2",
            "https://60s.crystelf.top/v2",
            "https://60s.mizhoubaobei.top/v2",
            "https://api.elysiayanyu.top/v2",
            "https://60s.zellon.top/v2"
    )

    fun base(value: String): String = value.trim().trimEnd('/')

    fun request(route: String, params: Map<String, String> = emptyMap(), baseUrl: String = DEFAULT_BASE,
                method: String = "GET", body: JSONObject? = null): JSONObject {
        val configured = base(baseUrl)
        val hosts = (listOf(configured) + AVAILABLE_HOSTS).distinct()
        val failures = mutableListOf<String>()
        hosts.forEach { host ->
            runCatching {
                val query = params.entries.joinToString("&") { entry ->
                    "${URLEncoder.encode(entry.key, Charsets.UTF_8.name())}=${URLEncoder.encode(entry.value, Charsets.UTF_8.name()).replace("+", "%20")}"
                }
                val address = if (query.isBlank()) "$host$route" else "$host$route?$query"
                val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 8_000
                    readTimeout = 12_000
                    doOutput = method == "POST"
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "X-Android-AiChat")
                    if (body != null) setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                try {
                    if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray()) }
                    val code = connection.responseCode
                    val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(512_000) }.orEmpty()
                    if (code in 200..299) JSONObject(text).also { if (it.optJSONObject("error") == null) return@runCatching it }
                    failures += "HTTP $code ${text.take(120)}"
                } finally {
                    connection.disconnect()
                }
            }.onFailure { failures += it.javaClass.simpleName + ": " + (it.message?.take(120).orEmpty()) }
        }
        throw IllegalStateException("60s 接口暂不可用：${failures.joinToString("；").take(220)}")
    }

    fun data(route: String, params: Map<String, String> = emptyMap(), baseUrl: String = DEFAULT_BASE): JSONObject =
            request(route, params, baseUrl).optJSONObject("data") ?: JSONObject()

    fun textList(body: JSONObject, keys: List<String>): List<String> {
        for (key in keys) body.optJSONArray(key)?.let { array ->
            return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("title") }
                    .filter(String::isNotBlank)
        }
        body.optJSONArray("news")?.let { array ->
            return (0 until array.length()).mapNotNull { array.optString(it) }.filter(String::isNotBlank)
        }
        return emptyList()
    }

    fun mapList(body: JSONObject, keys: List<String>): List<JSONObject> {
        for (key in keys) body.optJSONArray(key)?.let { array ->
            return (0 until array.length()).mapNotNull(array::optJSONObject)
        }
        return emptyList()
    }
}
