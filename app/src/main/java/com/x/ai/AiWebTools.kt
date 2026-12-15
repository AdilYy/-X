package com.x.ai

import com.x.core.XLog
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * 自动回复默认可用的网页搜索与正文读取。
 */
internal object AiWebTools {
    private const val TIMEOUT_MS = 12_000
    private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    private const val MAX_SEARCH_RESULTS = 6
    private const val MAX_TITLE_CHARS = 200
    private const val MAX_DESCRIPTION_CHARS = 400
    private const val MAX_PAGE_CHARS = 12_000
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    val schema: JsonArray = buildJsonArray {
        add(tool("search_web", "搜索公开互联网，返回网页标题、来源链接和摘要；需要准确细节时再读取原文。",
                mapOf("query" to "完整的搜索词，可包含时间和限定条件")))
        add(tool("read_url", "读取指定网页或数据接口的正文，返回纯文本。",
                mapOf("url" to "完整的 http 或 https 链接")))
    }

    /** 同一批工具在 Responses 接口里的声明形式。 */
    val responsesSchema: JsonArray = buildJsonArray {
        schema.forEach { item ->
            val function = (item as? JsonObject)?.get("function") as? JsonObject ?: return@forEach
            add(buildJsonObject {
                put("type", "function")
                put("name", (function["name"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                put("description", (function["description"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                put("parameters", function["parameters"] ?: buildJsonObject { put("type", "object") })
            })
        }
    }

    /** 执行一次工具调用，返回可直接回填给模型的文本。 */
    fun run(name: String, arguments: String, call: AiCall): String {
        call.check()
        val args = runCatching { Json.parseToJsonElement(arguments.ifBlank { "{}" }) as? JsonObject }.getOrNull()
                ?: JsonObject(emptyMap())
        fun arg(key: String): String = (args[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        val result = when (name) {
            "search_web" -> search(arg("query"), call)
            "read_url" -> readUrl(arg("url"), call)
            else -> "没有名为 $name 的工具"
        }
        XLog.trace("X/AI", "工具完成 name=$name chars=${result.length}")
        return result.ifBlank { "工具没有返回内容" }
    }

    fun register(registry: AiToolRegistry, call: AiCall, verify: () -> Unit = {}) {
        schema.forEach { item ->
            val function = item.jsonObject.getValue("function").jsonObject
            val name = function.getValue("name").jsonPrimitive.content
            registry.add(name, function.getValue("description").jsonPrimitive.content,
                    function.getValue("parameters").jsonObject, parallel = true) { args -> verify(); run(name, args.toString(), call) }
        }
    }

    private fun search(query: String, call: AiCall): String {
        require(query.isNotBlank()) { "搜索词为空" }
        val response = httpGet("https://www.bing.com/search?format=rss&q=" + java.net.URLEncoder.encode(query, "UTF-8"), call)
        return searchResults(response)
    }

    internal fun searchResults(xml: String): String {
        require(!xml.contains("<!DOCTYPE", ignoreCase = true)) { "搜索响应含不支持的文档声明" }
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isValidating = false
            isExpandEntityReferences = false
        }
        val document = factory.newDocumentBuilder().parse(java.io.ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        val items = document.getElementsByTagName("item")
        val results = ArrayList<String>(MAX_SEARCH_RESULTS)
        val seen = HashSet<String>()
        for (index in 0 until items.length) {
            if (results.size >= MAX_SEARCH_RESULTS) break
            val item = items.item(index) as? org.w3c.dom.Element ?: continue
            fun text(name: String): String = item.getElementsByTagName(name).item(0)?.textContent.orEmpty().trim()
            val url = text("link")
            if (!isPublicUrl(url) || !seen.add(url)) continue
            val title = clip(text("title"), MAX_TITLE_CHARS)
            val description = clip(htmlToText(text("description")), MAX_DESCRIPTION_CHARS)
            results += "$title\n$url\n$description"
        }
        return results.joinToString("\n\n").ifBlank { "本次搜索没有返回可读结果；不能据此声称目标事实不存在。" }
    }

    private fun readUrl(raw: String, call: AiCall): String {
        val url = raw.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        require(isPublicUrl(url)) { "只能读取公网网页" }
        val text = htmlToText(httpGet(url, call))
        require(text.isNotBlank()) { "页面没有可读正文" }
        return "网页正文：\n" + clip(text, MAX_PAGE_CHARS)
    }

    private fun clip(value: String, limit: Int): String {
        if (value.length <= limit) return value
        var end = limit.coerceAtLeast(0)
        if (end > 0 && value[end - 1].isHighSurrogate()) end--
        return value.substring(0, end) + "…（后文已省略）"
    }

    private fun httpGet(url: String, call: AiCall, redirects: Int = 0): String {
        call.check()
        require(isPublicUrl(url)) { "只能读取公网网页" }
        val addresses = java.net.InetAddress.getAllByName(URL(url).host)
        require(addresses.isNotEmpty() && addresses.none { it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                it.isSiteLocalAddress || it.isMulticastAddress || it.address.size == 16 && it.address[0].toInt() and 0xfe == 0xfc }) { "只能读取公网网页" }
        val connection = URL(url).openConnection() as HttpURLConnection
        val detach = call.attach(AiCancellation { connection.disconnect() })
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", UA)
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            connection.setRequestProperty("Accept-Encoding", "gzip")
            val code = connection.responseCode
            if (code in 300..399) {
                require(redirects < 5) { "网页重定向次数过多" }
                val next = URL(URL(url), connection.getHeaderField("Location") ?: error("网页重定向缺少地址")).toString()
                require(!url.startsWith("https://") || next.startsWith("https://")) { "网页地址不能降为 HTTP" }
                return httpGet(next, call, redirects + 1)
            }
            require(code in 200..299) { "HTTP $code" }
            return readBody(connection.inputStream, connection.contentEncoding, connection.contentType, check = call::check)
        } finally {
            detach()
            connection.disconnect()
        }
    }

    /** 读取响应正文，按声明解压并限制解压后的字节数。 */
    internal fun readBody(stream: InputStream, contentEncoding: String?, contentType: String?,
                          maxBytes: Int = MAX_BODY_BYTES, check: () -> Unit = {}): String {
        val input = if (contentEncoding.orEmpty().contains("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream
        val output = ByteArrayOutputStream()
        input.use { source ->
            val buffer = ByteArray(8192)
            while (true) {
                check()
                val count = source.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                require(output.size() <= maxBytes) { "网页内容过大" }
            }
        }
        val encoding = Regex("charset=\\s*[\"']?([^;\\s\"']+)", RegexOption.IGNORE_CASE)
                .find(contentType.orEmpty())?.groupValues?.get(1)
        val charset = encoding?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(output.toByteArray(), charset)
    }

    private fun htmlToText(html: String): String = html
            .replace(Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</h[1-6]>|</li>"), "\n")
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
            .replace(Regex("[ \\t\\u000B\\f\\r]+"), " ")
            .replace(Regex("\\n{2,}"), "\n")
            .trim()

    private fun isPublicUrl(url: String): Boolean = runCatching {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return@runCatching false
        val uri = java.net.URI(url)
        val host = uri.host.orEmpty().lowercase().removePrefix("[").removeSuffix("]")
        uri.rawUserInfo == null && host.isNotBlank() && host != "localhost" && host != "::1" && !host.endsWith(".local") &&
                !PRIVATE_HOST.containsMatchIn(host)
    }.getOrDefault(false)

    private fun tool(name: String, description: String, properties: Map<String, String>): JsonObject = buildJsonObject {
        put("type", "function")
        put("function", buildJsonObject {
            put("name", name)
            put("description", description)
            put("parameters", buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    properties.forEach { (key, value) ->
                        put(key, buildJsonObject { put("type", "string"); put("description", value) })
                    }
                })
                put("required", buildJsonArray { properties.keys.forEach { add(JsonPrimitive(it)) } })
            })
        })
    }

    private val PRIVATE_HOST = Regex("^(127\\.|10\\.|192\\.168\\.|169\\.254\\.|172\\.(1[6-9]|2\\d|3[01])\\.|0\\.)")
}
