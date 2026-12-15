package com.x.ai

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

    fun register(registry: AiToolRegistry, call: AiCall, verify: () -> Unit = {}) {
        fun add(name: String, description: String, key: String, hint: String, execute: (String) -> String) {
            val schema = AiToolRegistry.objectSchema(mapOf(key to AiToolRegistry.string(hint)))
            registry.add(name, description, schema, parallel = true, validate = { args ->
                val value = args[key] as? JsonPrimitive
                require(value?.isString == true && value.content.isNotBlank()) { "请填写$hint" }
            }) { args ->
                call.check()
                verify()
                execute(args.getValue(key).jsonPrimitive.content.trim())
            }
        }
        add("search_web", "搜索公开互联网，返回网页标题、来源链接和摘要，需要准确细节时再读取原文。",
                "query", "完整的搜索词，可包含时间和限定条件") { search(it, call) }
        add("read_url", "读取指定网页或数据接口的正文，返回纯文本。",
                "url", "完整的 http 或 https 链接") { readUrl(it, call) }
    }

    private fun search(query: String, call: AiCall): String {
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
        return pageText(URL(url).host, httpGet(url, call))
    }

    internal fun pageText(source: String, html: String): String {
        val article = Regex("(?is)<(?:article|main)\\b[^>]*>(.*?)</(?:article|main)>")
                .find(html)?.groupValues?.get(1)
        val body = article?.let(::htmlToText)?.takeIf { it.isNotBlank() }
        val text = body ?: htmlToText(html)
        require(text.isNotBlank()) { "页面没有可读正文" }
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1).orEmpty()
        val blocked = Regex("(?i)^(请先登录|需要登录|登录后查看|安全验证|访问受限|环境异常|请完成验证|sign in|log in|access denied|just a moment)(?:[\\s，。！·…|_-]|$)")
        require(!blocked.containsMatchIn(title.trim()) && !blocked.containsMatchIn(text)) {
            "网页要求登录或验证，未获取正文，请勿依据提示页总结"
        }
        val status = if (text.length > MAX_PAGE_CHARS) "已截断" else "未截断"
        return "来源 $source，正文 ${text.length} 字，$status\n" + clip(text, MAX_PAGE_CHARS)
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

    private val PRIVATE_HOST = Regex("^(127\\.|10\\.|192\\.168\\.|169\\.254\\.|172\\.(1[6-9]|2\\d|3[01])\\.|0\\.)")
}
