package com.x.feature.wechat

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** 智能对话的通用外部 API 接口，命中关键词时直接请求并返回解析结果或媒体。 */
internal data class AiChatExternalApi(
        val name: String,
        val enabled: Boolean = true,
        val keywords: String,
        val url: String,
        val field: String = "",
        val limit: Int = 8
)

internal enum class AiChatMediaKind { IMAGE, AUDIO, VIDEO }

internal sealed interface AiChatExternalResult {
    data class Text(val value: String) : AiChatExternalResult
    data class Media(
            val kind: AiChatMediaKind,
            val file: File,
            val mime: String = ""
    ) : AiChatExternalResult
}

internal data class AiChatDecodedMedia(val kind: AiChatMediaKind, val mime: String, val bytes: ByteArray)

internal object AiChatExternalApiSupport {
    const val MAX_COUNT = 20
    const val MAX_TEXT = 100_000
    const val MAX_RESULT = 3_000
    const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
    const val MAX_AUDIO_BYTES = 25 * 1024 * 1024
    const val MAX_VIDEO_BYTES = 64 * 1024 * 1024
    private const val MAX_TEXT_BYTES = 400_000
    private const val MAX_ERROR_TEXT = 1_024
    private const val SNIFF_BYTES = 8_192
    private const val CONNECT_TIMEOUT = 15_000
    private const val READ_TIMEOUT = 60_000
    private const val MAX_REDIRECTS = 5
    private val COUNTER = AtomicLong()

    private val QUERY_PREFIX = Regex(
            "^(?:请问|帮我|帮忙|麻烦|给我|我想|我要|查询|查一下|查下|查看|查|搜索|搜一下|搜下|搜|" +
                    "获取|生成|来一个|来张|来一张|来个|来|看看|看一下|看下|看|告诉我|说说|讲讲|一下|" +
                    "今天|现在|当前|实时|最新)+"
    )
    private val QUERY_SUFFIX = Regex(
            "(?:怎么样|如何|是什么|是多少|多少|什么|吗|呢|啊|呀|吧|的|了|呗|嘛|谢谢|今天|今日|现在)+$"
    )
    private val QUERY_JUNK = " \t\r\n，。！？；：、,.!?;:\"'“”‘’（）()[]【】《》<>".toSet() + '\u3000'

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

    fun matches(api: AiChatExternalApi, text: String): Boolean {
        if (!api.enabled) return false
        val groups = keywordGroups(api.keywords)
        return groups.isNotEmpty() && groups.all { alternatives ->
            alternatives.any { keyword -> text.contains(keyword, ignoreCase = true) }
        }
    }

    /** 多个接口同时命中时，优先选择触发关键词更具体的接口（如「天气预报」优先于「天气」）。 */
    fun bestMatch(apis: List<AiChatExternalApi>, text: String): AiChatExternalApi? =
            apis.filter { matches(it, text) }
                    .maxByOrNull { api ->
                        keywordGroups(api.keywords).sumOf { group ->
                            group.filter { keyword -> text.contains(keyword, ignoreCase = true) }
                                    .maxOfOrNull(String::length) ?: 0
                        }
                    }

    private fun keywordGroups(keywords: String): List<List<String>> =
            keywords.split(Regex("\\s+")).filter(String::isNotBlank).map { group ->
                group.split('|').map(String::trim).filter(String::isNotBlank)
            }.filter(List<String>::isNotEmpty)

    fun template(value: String, query: String): String {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name()).replace("+", "%20")
        return value.replace("{{query}}", encoded)
    }

    /** 去掉触发关键词和「帮我 / 怎么样 / 今天」等口语词，供 60s 天气、百科、翻译等查询参数使用。 */
    fun queryText(api: AiChatExternalApi, text: String): String {
        var query = text.trim()
        val terms = keywordGroups(api.keywords).flatten().distinct().sortedByDescending(String::length)
        terms.forEach { term -> query = query.replace(term, " ", ignoreCase = true) }
        query = trimQuery(query.replace(Regex("\\s+"), " "))
        var guard = 0
        while (guard++ < 6) {
            val next = trimQuery(query.replace(QUERY_PREFIX, "").replace(QUERY_SUFFIX, ""))
            if (next == query) break
            query = next
        }
        return query
    }

    private fun trimQuery(value: String): String =
            value.trim { it.isWhitespace() || it in QUERY_JUNK }

    fun templateFor(api: AiChatExternalApi, text: String): String = template(api.url, queryText(api, text))

    fun request(api: AiChatExternalApi, query: String, directory: File? = null): AiChatExternalResult {
        val url = templateFor(api, query)
        val opened = open(url, "*/*")
        val text: String
        try {
            val stream = BufferedInputStream(opened.connection.inputStream)
            try {
                val head = readUpTo(stream, SNIFF_BYTES)
                val kind = AiChatMediaSniff.kind(opened.contentType, head, opened.finalUrl)
                if (kind != null) {
                    val dir = requireNotNull(directory) { "缺少媒体保存目录" }
                    return saveMedia(stream, head, kind, opened.contentType, dir, opened.finalUrl)
                }
                val bytes = readTextBytes(stream, head)
                text = stripBom(String(bytes, charsetOf(opened.contentType))).trim()
            } finally {
                try { stream.close() } catch (_: Exception) { }
            }
        } finally {
            opened.connection.disconnect()
        }
        if (text.isEmpty()) return AiChatExternalResult.Text("")
        val json = parseJsonObject(text)
        if (json != null) {
            directoryListingError(json)?.let { throw IllegalStateException(it) }
            apiError(json)?.let { throw IllegalStateException(it) }
            if (directory != null) {
                configuredMediaReference(json, api)?.let { reference ->
                    return loadMediaReference(reference, directory)
                }
                if (api.field.isBlank()) {
                    autoMediaReference(json)?.let { reference ->
                        return loadMediaReference(reference, directory)
                    }
                }
            }
            return AiChatExternalResult.Text(renderRoot(json, api))
        }
        val array = parseJsonArray(text)
        if (array != null) return AiChatExternalResult.Text(render(array, api.limit))
        val trimmed = text.trim().removeSurrounding("\"")
        if (directory != null) {
            mediaReference(trimmed)?.let { reference -> return loadMediaReference(reference, directory) }
        }
        return AiChatExternalResult.Text(text.take(MAX_RESULT))
    }

    fun extract(body: String, api: AiChatExternalApi): String {
        val trimmed = body.trim()
        val root = parseJsonObject(trimmed)
        if (root != null) {
            directoryListingError(root)?.let { throw IllegalStateException(it) }
            apiError(root)?.let { throw IllegalStateException(it) }
            return renderRoot(root, api)
        }
        val array = parseJsonArray(trimmed)
        if (array != null) return render(array, api.limit)
        return body.take(MAX_RESULT)
    }

    private fun renderRoot(root: JSONObject, api: AiChatExternalApi): String {
        val source = root.optJSONObject("data") ?: root
        val value = if (api.field.isBlank()) source
        else JSONPath.read(root, api.field) ?: JSONPath.read(source, api.field) ?: return ""
        return render(value, api.limit)
    }

    /** 把纯文本或 JSON 数组文本渲染成可读条目，便于在提示词里直接引用。 */
    fun format(value: String, api: AiChatExternalApi): String =
            runCatching { JSONArray(value) }.map { render(it, api.limit) }
                    .getOrElse { value.take(MAX_RESULT) }

    private fun directoryListingError(root: JSONObject): String? =
            if (root.optString("api_name") == "60s-api" && root.optJSONArray("endpoints") != null) {
                "这是 60s API 目录地址，请在外部接口页使用「60s API 预设」选择具体功能"
            } else null

    private fun apiError(root: JSONObject): String? {
        val rawCode = root.opt("code")
        val code = when (rawCode) {
            is Number -> rawCode.toInt()
            is String -> rawCode.toIntOrNull()
            else -> null
        }
        if (code != null && code >= 400) {
            val detail = root.optJSONObject("data")?.optString("error")?.takeIf(String::isNotBlank)
                    ?: root.optString("error").takeIf(String::isNotBlank)
                    ?: root.optString("message").takeIf(String::isNotBlank)
                    ?: root.optString("msg").takeIf(String::isNotBlank)
                    ?: "错误码 $code"
            return "接口返回错误：${detail.replace(Regex("\\s+"), " ").take(180)}"
        }
        if (!root.optBoolean("success", true)) {
            val detail = root.optString("message").ifBlank { root.optString("msg") }.ifBlank { "请求失败" }
            return "接口返回错误：${detail.replace(Regex("\\s+"), " ").take(180)}"
        }
        return null
    }

    private fun configuredMediaReference(root: JSONObject, api: AiChatExternalApi): String? {
        if (api.field.isBlank()) return null
        val source = root.optJSONObject("data") ?: root
        val value = JSONPath.read(root, api.field)
                ?: if (source !== root) JSONPath.read(source, api.field) else null
        return mediaReferenceFromValue(value)
    }

    private val MEDIA_OBJECT_KEYS = listOf("url", "src", "audio", "image", "video", "cover", "link", "file")
    private val AUTO_MEDIA_KEYS = listOf(
            "image_url", "image", "img", "cover", "picture",
            "audio_url", "audio", "music", "video_url", "video", "url", "src", "file"
    )
    private val META_KEYS = setOf("code", "status", "success", "message", "msg", "error",
            "request_id", "requestid", "timestamp", "time")

    private fun mediaReferenceFromValue(value: Any?, depth: Int = 0): String? {
        if (depth > 4) return null
        return when (value) {
            is String -> value.trim().takeIf { isHttpUrl(it) || isDataMediaUrl(it) }
            is JSONObject -> MEDIA_OBJECT_KEYS.firstNotNullOfOrNull { key ->
                mediaReferenceFromValue(value.opt(key), depth + 1)
            }
            is JSONArray -> (0 until minOf(value.length(), 4)).firstNotNullOfOrNull { index ->
                mediaReferenceFromValue(value.opt(index), depth + 1)
            }
            else -> null
        }
    }

    private fun autoMediaReference(root: JSONObject): String? {
        val candidates = listOfNotNull(root.optJSONObject("data"), root)
        for (candidate in candidates) {
            if (!looksLikeMediaOnly(candidate)) continue
            AUTO_MEDIA_KEYS.firstNotNullOfOrNull { key ->
                mediaReferenceFromValue(candidate.opt(key))
            }?.let { return it }
        }
        return null
    }

    private fun looksLikeMediaOnly(value: JSONObject): Boolean {
        var hasMedia = false
        val keys = value.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val lower = key.lowercase(Locale.ROOT)
            if (lower in META_KEYS) continue
            if (lower in AUTO_MEDIA_KEYS) {
                if (mediaReferenceFromValue(value.opt(key)) != null) hasMedia = true
                continue
            }
            if (!isBlankJson(value.opt(key))) return false
        }
        return hasMedia
    }

    private fun isBlankJson(value: Any?): Boolean = when (value) {
        null, JSONObject.NULL -> true
        is String -> value.isBlank()
        is JSONArray -> value.length() == 0
        is JSONObject -> value.length() == 0
        else -> false
    }

    fun isHttpUrl(value: String): Boolean =
            value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

    fun isDataMediaUrl(value: String): Boolean {
        val lower = value.trim().lowercase(Locale.ROOT)
        return lower.startsWith("data:image/") || lower.startsWith("data:audio/") || lower.startsWith("data:video/")
    }

    /** 纯文本响应只有整段就是媒体链接或 data URL 时才自动下载，避免把普通链接当媒体。 */
    fun mediaReference(value: String): String? {
        val trimmed = value.trim()
        if (isDataMediaUrl(trimmed)) return trimmed
        if (trimmed.isEmpty() || trimmed.length > 4096 || !isHttpUrl(trimmed) || trimmed.any(Char::isWhitespace)) return null
        val extension = urlExtension(trimmed)
        return if (extension in MEDIA_EXTENSIONS) trimmed else null
    }

    private fun loadMediaReference(reference: String, directory: File): AiChatExternalResult.Media {
        if (isDataMediaUrl(reference)) return saveDataUrl(reference, directory)
        val candidates = if (reference.startsWith("http://", ignoreCase = true)) {
            listOf("https://" + reference.substring("http://".length), reference)
        } else {
            listOf(reference)
        }
        var lastError: Exception? = null
        for (candidate in candidates) {
            val opened = try {
                open(candidate, "*/*")
            } catch (error: Exception) {
                lastError = error
                continue
            }
            try {
                val stream = BufferedInputStream(opened.connection.inputStream)
                try {
                    val head = readUpTo(stream, SNIFF_BYTES)
                    val kind = AiChatMediaSniff.kind(opened.contentType, head, opened.finalUrl)
                            ?: error("接口返回的链接不是可发送的图片、音频或视频")
                    return saveMedia(stream, head, kind, opened.contentType, directory, opened.finalUrl)
                } finally {
                    try { stream.close() } catch (_: Exception) { }
                }
            } catch (error: Exception) {
                lastError = error
            } finally {
                opened.connection.disconnect()
            }
        }
        throw lastError ?: IllegalStateException("媒体下载失败")
    }

    fun decodeDataUrl(value: String, limit: Int = MAX_IMAGE_BYTES): AiChatDecodedMedia {
        require(isDataMediaUrl(value)) { "不支持的 data URL 类型" }
        val comma = value.indexOf(',')
        require(comma > 5) { "data URL 格式无效" }
        val header = value.substring(5, comma).lowercase(Locale.ROOT)
        val payload = value.substring(comma + 1)
        val mime = header.substringBefore(';').trim()
        val kind = AiChatMediaSniff.kindFromMime(mime) ?: error("不支持的 data URL 媒体类型")
        val base64 = header.split(';').any { it.trim() == "base64" }
        val bytes = if (base64) {
            val clean = payload.filterNot(Char::isWhitespace)
            require(clean.length <= ((limit + 2) / 3 * 4 + 16)) { "媒体文件超过大小限制" }
            try {
                Base64.getDecoder().decode(clean)
            } catch (error: IllegalArgumentException) {
                throw IllegalStateException("data URL Base64 解码失败", error)
            }
        } else {
            runCatching { java.net.URLDecoder.decode(payload, Charsets.UTF_8.name()).toByteArray(Charsets.UTF_8) }
                    .getOrElse { throw IllegalStateException("data URL 文本解码失败", it) }
        }
        require(bytes.isNotEmpty()) { "data URL 没有媒体内容" }
        require(bytes.size <= limit) { "媒体文件超过大小限制" }
        return AiChatDecodedMedia(kind, mime, bytes)
    }

    private fun saveDataUrl(reference: String, directory: File): AiChatExternalResult.Media {
        val headerEnd = reference.indexOf(',')
        val mime = reference.substring(5, headerEnd).substringBefore(';').trim().lowercase(Locale.ROOT)
        val kind = AiChatMediaSniff.kindFromMime(mime) ?: error("不支持的 data URL 媒体类型")
        val decoded = decodeDataUrl(reference, AiChatMediaSniff.maxBytes(kind))
        val extension = AiChatMediaSniff.extension(decoded.kind, decoded.mime, decoded.bytes, "")
        val file = mediaFile(directory, decoded.kind, extension)
        file.writeBytes(decoded.bytes)
        return AiChatExternalResult.Media(decoded.kind, file, decoded.mime)
    }

    private fun saveMedia(
            stream: InputStream,
            head: ByteArray,
            kind: AiChatMediaKind,
            contentType: String,
            directory: File,
            sourceUrl: String
    ): AiChatExternalResult.Media {
        val limit = AiChatMediaSniff.maxBytes(kind)
        var total = head.size.toLong()
        require(total <= limit) { "媒体文件超过大小限制" }
        if (!directory.isDirectory && !directory.mkdirs()) error("无法创建媒体缓存目录")
        val extension = AiChatMediaSniff.extension(kind, contentType, head, sourceUrl)
        val file = mediaFile(directory, kind, extension)
        try {
            file.outputStream().buffered().use { output ->
                output.write(head)
                val buffer = ByteArray(16_384)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= limit) { "媒体文件超过大小限制" }
                    output.write(buffer, 0, count)
                }
            }
            require(file.length() > 0L) { "媒体文件为空" }
            return AiChatExternalResult.Media(kind, file, contentType.substringBefore(';').trim().lowercase(Locale.ROOT))
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }

    private fun mediaFile(directory: File, kind: AiChatMediaKind, extension: String): File {
        if (!directory.isDirectory) directory.mkdirs()
        val name = "x_${kind.name.lowercase(Locale.ROOT)}_${System.currentTimeMillis()}_${COUNTER.incrementAndGet()}.$extension"
        return File(directory, name)
    }

    private class Opened(val connection: HttpURLConnection, val finalUrl: String, val contentType: String)

    private fun open(url: String, accept: String): Opened {
        var current = parseUri(url)
        for (attempt in 0..MAX_REDIRECTS) {
            val uri = current
            val connection = (uri.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) X")
            }
            val code = try {
                connection.responseCode
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("接口 HTTP $code：缺少重定向地址")
                if (attempt >= MAX_REDIRECTS) throw IllegalStateException("接口重定向次数过多")
                current = try {
                    parseUri(uri.resolve(location.trim().replace(" ", "%20")).toString())
                } catch (error: Exception) {
                    throw IllegalStateException("接口重定向地址无效", error)
                }
                continue
            }
            if (code !in 200..299) {
                val detail = runCatching {
                    connection.errorStream?.use { stream -> readLimitedText(stream, MAX_ERROR_TEXT) }
                }.getOrNull().orEmpty().trim().replace(Regex("\\s+"), " ")
                connection.disconnect()
                throw IllegalStateException("接口 HTTP $code" + if (detail.isNotEmpty()) "：${detail.take(180)}" else "")
            }
            return Opened(connection, uri.toString(), connection.contentType.orEmpty())
        }
        throw IllegalStateException("接口重定向次数过多")
    }

    private fun parseUri(raw: String): URI {
        val cleaned = raw.trim().replace(" ", "%20")
        val uri = try {
            URI(cleaned)
        } catch (error: Exception) {
            throw IllegalArgumentException("接口地址无效", error)
        }
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) { "接口地址无效" }
        require(!uri.host.isNullOrBlank()) { "接口地址无效" }
        return uri
    }

    private fun readUpTo(stream: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(limit, 4096))
        val buffer = ByteArray(minOf(4096, limit))
        while (output.size() < limit) {
            val count = stream.read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun readTextBytes(stream: InputStream, head: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(minOf(MAX_TEXT_BYTES, head.size + 4096))
        output.write(head)
        val buffer = ByteArray(8192)
        while (output.size() < MAX_TEXT_BYTES) {
            val count = stream.read(buffer, 0, minOf(buffer.size, MAX_TEXT_BYTES - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun readLimitedText(stream: InputStream, limit: Int): String {
        val output = ByteArrayOutputStream(minOf(limit, 4096))
        val buffer = ByteArray(minOf(1024, limit))
        while (output.size() < limit) {
            val count = stream.read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return String(output.toByteArray(), Charsets.UTF_8)
    }

    private fun stripBom(value: String): String = value.removePrefix("\uFEFF")

    private fun charsetOf(contentType: String): Charset {
        val name = Regex("charset\\s*=\\s*([^;\\s]+)", RegexOption.IGNORE_CASE)
                .find(contentType)?.groupValues?.getOrNull(1)?.trim('"', '\'')
        return name?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
    }

    private fun parseJsonObject(text: String): JSONObject? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching { JSONObject(trimmed) }.getOrNull()
    }

    private fun parseJsonArray(text: String): JSONArray? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("[")) return null
        return runCatching { JSONArray(trimmed) }.getOrNull()
    }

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

    private val MEDIA_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp",
            "mp3", "wav", "ogg", "oga", "m4a", "aac", "amr", "flac", "silk", "opus",
            "mp4", "webm", "3gp", "avi", "flv", "mkv", "mov"
    )

    private fun urlExtension(url: String): String {
        val path = runCatching { URI(url).path }.getOrNull()
                ?: url.substringBefore('?').substringBefore('#')
        val raw = path.substringAfterLast('/').substringAfterLast('.', "")
                .lowercase(Locale.ROOT)
        return raw.takeWhile { it.isLetterOrDigit() }
    }
}

/** 按 Content-Type、文件头魔数与 URL 后缀识别可发送的媒体类型。 */
internal object AiChatMediaSniff {
    private val MIME_EXTENSION = mapOf(
            "image/jpeg" to "jpg", "image/jpg" to "jpg", "image/png" to "png", "image/gif" to "gif",
            "image/webp" to "webp", "image/bmp" to "bmp",
            "audio/mpeg" to "mp3", "audio/mp3" to "mp3", "audio/wav" to "wav", "audio/x-wav" to "wav",
            "audio/wave" to "wav", "audio/vnd.wave" to "wav", "audio/ogg" to "ogg", "audio/opus" to "opus",
            "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/aac" to "aac", "audio/amr" to "amr",
            "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/silk" to "silk",
            "video/mp4" to "mp4", "video/webm" to "webm", "video/3gpp" to "3gp",
            "video/x-msvideo" to "avi", "video/avi" to "avi", "video/x-flv" to "flv",
            "video/x-matroska" to "mkv", "video/quicktime" to "mov"
    )
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
    private val AUDIO_EXTENSIONS = setOf("mp3", "wav", "ogg", "oga", "m4a", "aac", "amr", "flac", "silk", "opus")
    private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "3gp", "avi", "flv", "mkv", "mov")

    fun kind(contentType: String, head: ByteArray, url: String = ""): AiChatMediaKind? {
        val mime = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        magicKind(head, mime, url)?.let { return it }
        if (looksLikeText(head)) return null
        kindFromMime(mime)?.let { return it }
        return when (val extension = extensionOf(url)) {
            in IMAGE_EXTENSIONS -> AiChatMediaKind.IMAGE
            in AUDIO_EXTENSIONS -> AiChatMediaKind.AUDIO
            in VIDEO_EXTENSIONS -> AiChatMediaKind.VIDEO
            else -> null
        }
    }

    fun kindFromMime(mime: String): AiChatMediaKind? = when {
        mime.startsWith("image/") -> AiChatMediaKind.IMAGE
        mime.startsWith("audio/") -> AiChatMediaKind.AUDIO
        mime.startsWith("video/") -> AiChatMediaKind.VIDEO
        else -> null
    }

    fun maxBytes(kind: AiChatMediaKind): Int = when (kind) {
        AiChatMediaKind.IMAGE -> AiChatExternalApiSupport.MAX_IMAGE_BYTES
        AiChatMediaKind.AUDIO -> AiChatExternalApiSupport.MAX_AUDIO_BYTES
        AiChatMediaKind.VIDEO -> AiChatExternalApiSupport.MAX_VIDEO_BYTES
    }

    fun extension(kind: AiChatMediaKind, contentType: String, head: ByteArray, url: String): String {
        val mime = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        MIME_EXTENSION[mime]?.let { candidate ->
            if (compatible(kind, candidate)) return candidate
        }
        magicExtension(kind, head)?.let { return it }
        val fromUrl = extensionOf(url)
        if (fromUrl in allowedExtensions(kind)) return fromUrl
        return when (kind) {
            AiChatMediaKind.IMAGE -> "jpg"
            AiChatMediaKind.AUDIO -> "mp3"
            AiChatMediaKind.VIDEO -> "mp4"
        }
    }

    private fun allowedExtensions(kind: AiChatMediaKind): Set<String> = when (kind) {
        AiChatMediaKind.IMAGE -> IMAGE_EXTENSIONS
        AiChatMediaKind.AUDIO -> AUDIO_EXTENSIONS
        AiChatMediaKind.VIDEO -> VIDEO_EXTENSIONS
    }

    private fun compatible(kind: AiChatMediaKind, extension: String): Boolean = extension in allowedExtensions(kind)

    private fun extensionOf(url: String): String {
        if (url.isBlank()) return ""
        val path = runCatching { URI(url).path }.getOrNull()
                ?: url.substringBefore('?').substringBefore('#')
        return path.substringAfterLast('/').substringAfterLast('.', "")
                .lowercase(Locale.ROOT).takeWhile { it.isLetterOrDigit() }
    }

    private fun magicKind(head: ByteArray, mime: String, url: String): AiChatMediaKind? {
        if (head.size >= 8 && startsWith(head, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) return AiChatMediaKind.IMAGE
        if (head.size >= 3 && startsWith(head, 0xFF, 0xD8, 0xFF)) return AiChatMediaKind.IMAGE
        if (head.size >= 6 && (ascii(head, 0, 6) == "GIF87a" || ascii(head, 0, 6) == "GIF89a")) return AiChatMediaKind.IMAGE
        if (head.size >= 2 && ascii(head, 0, 2) == "BM") return AiChatMediaKind.IMAGE
        if (head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "WEBP") return AiChatMediaKind.IMAGE
        if (head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "WAVE") return AiChatMediaKind.AUDIO
        if (head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "AVI ") return AiChatMediaKind.VIDEO
        if (head.size >= 4 && ascii(head, 0, 4) == "OggS") {
            return if (mime.startsWith("video/") || extensionOf(url) in VIDEO_EXTENSIONS) AiChatMediaKind.VIDEO else AiChatMediaKind.AUDIO
        }
        if (head.size >= 4 && ascii(head, 0, 4) == "fLaC") return AiChatMediaKind.AUDIO
        if (head.size >= 6 && ascii(head, 0, 6).startsWith("#!AMR")) return AiChatMediaKind.AUDIO
        if (head.size >= 7 && (ascii(head, 0, 7) == "#!SILK_" || (head[0] == 0x02.toByte() && head.size >= 8 && ascii(head, 1, 7) == "#!SILK_"))) {
            return AiChatMediaKind.AUDIO
        }
        if (head.size >= 3 && ascii(head, 0, 3) == "ID3") return AiChatMediaKind.AUDIO
        if (head.size >= 2 && (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0) {
            return AiChatMediaKind.AUDIO
        }
        if (head.size >= 12 && ascii(head, 4, 4) == "ftyp") {
            val brand = ascii(head, 8, 4)
            if (mime.startsWith("audio/") || extensionOf(url) in setOf("m4a", "m4b") || brand.startsWith("M4A") || brand.startsWith("M4B")) {
                return AiChatMediaKind.AUDIO
            }
            return AiChatMediaKind.VIDEO
        }
        if (head.size >= 4 && startsWith(head, 0x1A, 0x45, 0xDF, 0xA3)) {
            return if (mime.startsWith("audio/") || extensionOf(url) == "weba") AiChatMediaKind.AUDIO else AiChatMediaKind.VIDEO
        }
        if (head.size >= 3 && ascii(head, 0, 3) == "FLV") return AiChatMediaKind.VIDEO
        return null
    }

    private fun magicExtension(kind: AiChatMediaKind, head: ByteArray): String? {
        return when (kind) {
            AiChatMediaKind.IMAGE -> when {
                head.size >= 8 && startsWith(head, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "png"
                head.size >= 3 && startsWith(head, 0xFF, 0xD8, 0xFF) -> "jpg"
                head.size >= 6 && ascii(head, 0, 3) == "GIF" -> "gif"
                head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "WEBP" -> "webp"
                head.size >= 2 && ascii(head, 0, 2) == "BM" -> "bmp"
                else -> null
            }
            AiChatMediaKind.AUDIO -> when {
                head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "WAVE" -> "wav"
                head.size >= 4 && ascii(head, 0, 4) == "OggS" -> "ogg"
                head.size >= 4 && ascii(head, 0, 4) == "fLaC" -> "flac"
                head.size >= 6 && ascii(head, 0, 6).startsWith("#!AMR") -> "amr"
                head.size >= 7 && (ascii(head, 0, 7) == "#!SILK_" || (head[0] == 0x02.toByte() && head.size >= 8 && ascii(head, 1, 7) == "#!SILK_")) -> "silk"
                head.size >= 12 && ascii(head, 4, 4) == "ftyp" -> "m4a"
                head.size >= 3 && ascii(head, 0, 3) == "ID3" -> "mp3"
                head.size >= 2 && (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0 -> "mp3"
                else -> null
            }
            AiChatMediaKind.VIDEO -> when {
                head.size >= 12 && ascii(head, 4, 4) == "ftyp" -> "mp4"
                head.size >= 4 && startsWith(head, 0x1A, 0x45, 0xDF, 0xA3) -> "webm"
                head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "AVI " -> "avi"
                head.size >= 3 && ascii(head, 0, 3) == "FLV" -> "flv"
                else -> null
            }
        }
    }

    /** 响应头声称是媒体但正文其实是 HTML / JSON 错误页时按文本处理。 */
    private fun looksLikeText(head: ByteArray): Boolean {
        val start = head.indexOfFirst { value ->
            val byte = value.toInt() and 0xFF
            byte != 0 && byte != 9 && byte != 10 && byte != 13 && byte != 32
        }
        if (start < 0 || start >= head.size) return false
        val first = head[start].toInt() and 0xFF
        if (first == '{'.code || first == '['.code || first == '<'.code) return true
        val end = minOf(head.size, start + 24)
        for (index in start until end) {
            val value = head[index].toInt() and 0xFF
            if (value != 9 && value != 10 && value != 13 && value !in 32..126) return false
        }
        return true
    }

    private fun startsWith(head: ByteArray, vararg expected: Int): Boolean {
        if (head.size < expected.size) return false
        for (index in expected.indices) {
            if ((head[index].toInt() and 0xFF) != expected[index]) return false
        }
        return true
    }

    private fun ascii(head: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > head.size) return ""
        return String(head, offset, length, Charsets.ISO_8859_1)
    }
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
