package com.x.feature.wechat

import android.content.Context
import android.util.Base64
import com.x.core.XLog
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.host.SelfAccount
import com.x.host.XActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val AI_CHAT_TAG = "X/AiChat"
private const val AI_CHAT_NAMESPACE = "x_ai_chat"
private const val AI_CHAT_KEY = "ai_chat_settings"
private const val AI_CHAT_MAX_SKILL_CHARS = 256_000
private const val AI_CHAT_MAX_HISTORY = 12
private const val AI_CHAT_MAX_REPLY_CHARS = 2_000
private const val AI_CHAT_STATUS_KEY = "ai_chat_runtime_status"
private const val AI_CHAT_MEDIA_DIR = "x-ai-chat-media"
private const val AI_CHAT_MEDIA_MAX_AGE_MS = 6L * 60 * 60 * 1000
private const val AI_CHAT_MEDIA_MAX_BYTES = 64L * 1024 * 1024

internal data class AiChatSkill(
        val name: String,
        val content: String,
        val source: String = "",
        val resources: Map<String, String> = emptyMap()
)

internal data class AiChatSettings(
        val endpoint: String = "https://api.openai.com/v1/chat/completions",
        val protocol: String = "chat_completions",
        val key: String = "",
        val model: String = "",
        val prompt: String = "你是微信聊天助手。像普通微信用户一样自然、简洁地回答，结合上下文，不确定时明确说明。",
        val conversations: Set<String> = emptySet(),
        val skills: List<AiChatSkill> = emptyList(),
        val externalApis: List<AiChatExternalApi> = emptyList(),
        val skillRetrieval: Boolean = true
)

internal object AiChatSettingsStore {
    fun load(context: Context, account: String): AiChatSettings {
        if (account.isBlank()) return AiChatSettings()
        val prefs = AccountData.preferences(context, AI_CHAT_NAMESPACE, account)
        val raw = prefs.getString(AI_CHAT_KEY, "").orEmpty()
        if (raw.isBlank()) return AiChatSettings()
        return runCatching {
            val root = JSONObject(raw)
            val skills = root.optJSONArray("skills") ?: JSONArray()
            AiChatSettings(
                    endpoint = root.optString("endpoint", AiChatSettings().endpoint),
                    protocol = root.optString("protocol", AiChatSettings().protocol),
                    key = AiChatSecret.decrypt(context, root.optString("key")),
                    model = root.optString("model"),
                    prompt = root.optString("prompt", AiChatSettings().prompt),
                    conversations = (root.optJSONArray("conversations") ?: JSONArray()).toStringSet(),
                    skills = (0 until skills.length()).mapNotNull { index ->
                        val item = skills.optJSONObject(index) ?: return@mapNotNull null
                        AiChatSkill(item.optString("name"), item.optString("content"), item.optString("source"),
                                parseResources(item.optJSONObject("resources")))
                    }.filter { it.name.isNotBlank() && it.content.isNotBlank() }.take(20),
                    externalApis = parseExternalApis(root.optJSONArray("externalApis")),
                    skillRetrieval = root.optBoolean("skillRetrieval", true)
            )
        }.getOrElse { error ->
            XLog.w(AI_CHAT_TAG, "智能对话配置读取失败：${XLog.errorType(error)}")
            AiChatSettings()
        }
    }

    fun save(context: Context, account: String, value: AiChatSettings) {
        require(account.isNotBlank() && SelfAccount.wxid(context) == account) { "当前微信账号已变化" }
        require(value.endpoint.length <= 2048 && value.model.length <= 200 && value.key.length <= 8192)
        require(value.prompt.length <= AI_CHAT_MAX_SKILL_CHARS)
        require(value.skills.size <= 20 && value.skills.sumOf { it.content.length } <= AiChatSkillImport.MAX_TOTAL_CHARS)
        val json = JSONObject()
                .put("endpoint", value.endpoint.trim())
                .put("protocol", value.protocol)
                .put("key", AiChatSecret.encrypt(context, value.key.trim()))
                .put("model", value.model.trim())
                .put("prompt", value.prompt.trim())
                .put("conversations", JSONArray(value.conversations.toList()))
                .put("externalApis", jsonArray(value.externalApis))
                .put("skillRetrieval", value.skillRetrieval)
                .put("skills", JSONArray().apply {
                    value.skills.forEach { put(JSONObject().put("name", it.name).put("content", it.content)
                        .put("source", it.source).put("resources", skillResources(it))) }
                }).toString()
        check(AccountData.preferences(context, AI_CHAT_NAMESPACE, account).edit().putString(AI_CHAT_KEY, json).commit()) {
            "智能对话设置保存失败"
        }
    }

    private fun JSONArray.toStringSet(): Set<String> =
            (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }.toSet()

    fun bind(context: Context, account: String) {
        load(context, account)
    }
}

private fun parseExternalApis(raw: JSONArray?): List<AiChatExternalApi> =
        raw?.let { AiChatExternalApiSupport.parse(it) } ?: emptyList()

private fun jsonArray(apis: List<AiChatExternalApi>): JSONArray =
        AiChatExternalApiSupport.jsonArray(apis)

private fun parseResources(raw: JSONObject?): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    raw?.optJSONObject("files")?.let { files ->
        for (key in files.keys()) {
            val entry = files.optJSONObject(key)
            if (entry != null) result[entry.optString("path").takeIf(String::isNotBlank) ?: continue] =
                entry.optString("text")
        }
    }
    return result
}

private fun skillResources(skill: AiChatSkill): JSONObject = JSONObject().put("files", JSONObject().apply {
    skill.resources.forEach { (path, text) ->
        put(path, JSONObject().put("path", path).put("text", text.take(80_000)))
    }
})

internal object AiChatRuntimeStatus {
    fun set(context: Context, account: String, message: String) {
        if (account.isBlank()) return
        val value = "${System.currentTimeMillis()}|${message.replace(Regex("\\s+"), " ").take(220)}"
        AccountData.preferences(context, AI_CHAT_NAMESPACE, account).edit()
                .putString(AI_CHAT_STATUS_KEY, value).apply()
        XLog.i(AI_CHAT_TAG, "对话状态：${message.take(120)}")
    }

    fun get(context: Context, account: String): String {
        val raw = AccountData.preferences(context, AI_CHAT_NAMESPACE, account)
                .getString(AI_CHAT_STATUS_KEY, "").orEmpty()
        val timestamp = raw.substringBefore('|').toLongOrNull() ?: return "尚无触发记录"
        val text = raw.substringAfter('|', "")
        val ageSeconds = ((System.currentTimeMillis() - timestamp).coerceAtLeast(0L) / 1000L)
        val age = when {
            ageSeconds < 60 -> "${ageSeconds} 秒前"
            ageSeconds < 3600 -> "${ageSeconds / 60} 分钟前"
            else -> "${ageSeconds / 3600} 小时前"
        }
        return "$age · $text"
    }
}

internal object AiChatPrompt {
    private val heading = Regex("(?m)^#{1,4}\\s+.*$")

    fun system(settings: AiChatSettings, userText: String, repositoryIndex: String, repositoryRetrieve: String): String =
            buildString {
                append(settings.prompt.ifBlank { AiChatSettings().prompt })
                append("\n\n对话要求：像自然的微信聊天，先直接回应用户，通常用一到三句简洁表达；需要解释时再展开。")
                append("不要机械复述指令，不要为了展示技能而生硬套用无关内容。只在当前问题相关时使用技能片段或外部查询结果。")
                append("\n只根据可用信息回答，不得声称执行了未提供的操作。回复使用纯文本。")
                if (settings.externalApis.isNotEmpty()) {
                    append("\n\n已配置外部接口；命中触发关键词时，先调用接口并以接口返回结果为准，不要脱离结果回答。")
                }
                if (settings.skillRetrieval && repositoryIndex.isNotBlank()) {
                    append("\n\n[远程 Skill 资料]\n").append(repositoryIndex)
                }
                if (settings.skillRetrieval && repositoryRetrieve.isNotBlank()) {
                    append("\n\n[远程 Skill 检索内容]\n").append(repositoryRetrieve)
                }
                var budget = 16_000 - length
                settings.skills.forEach { skill ->
                    if (budget > 500) {
                        val excerpts = selectSkillExcerpts(skill, userText, minOf(5_000, budget - 80))
                        if (excerpts.isNotBlank()) {
                            append("\n\n[相关技能：").append(skill.name).append("]\n")
                            append(excerpts)
                                budget -= excerpts.length + skill.name.length + 16
                        }
                    }
                }
            }.take(16_000)

    fun selectSkillExcerpts(skill: AiChatSkill, userText: String, maxChars: Int = 8_000): String {
        val queryTerms = terms(userText)
        if (queryTerms.isEmpty()) return ""
        var skillContent = skill.content
        val resourceIndex = skillResourceIndex(skill, userText, maxChars / 2)
        if (resourceIndex.isNotBlank()) {
            skillContent = "$skillContent\n\n## 已导入资源\n$resourceIndex"
        }
        val sections = heading.findAll(skillContent).toList()
        if (sections.isEmpty()) {
            return skillContent.takeIf { relevance(it, queryTerms) > 0 }?.take(maxChars).orEmpty()
        }
        val prefixEnd = sections.firstOrNull()?.range?.first ?: minOf(skillContent.length, 4_000)
        val prefix = skillContent.substring(0, minOf(prefixEnd, 3_000)).trim()
        val chunks = sections.mapIndexed { index, match ->
            val end = sections.getOrNull(index + 1)?.range?.first ?: skillContent.length
            val text = skillContent.substring(match.range.first, end).trim()
            val title = match.value
            text to relevance(title + "\n" + text, queryTerms)
        }.filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(4)
        if (chunks.isEmpty()) return ""
        return buildString {
            append(prefix)
            var remaining = maxChars - length
            for ((text, _) in chunks) {
                if (remaining < 400) break
                val excerpt = text.take(minOf(remaining, 3_000))
                append("\n\n").append(excerpt)
                remaining -= excerpt.length + 2
            }
        }.take(maxChars)
    }

    private fun skillResourceIndex(skill: AiChatSkill, userText: String, maxChars: Int): String {
        if (skill.resources.isEmpty()) return ""
        val terms = terms(userText)
        if (terms.isEmpty()) return ""
        val result = StringBuilder()
        val seen = mutableSetOf<String>()
        skill.resources.forEach { (path, content) ->
            if (result.length >= maxChars) return@forEach
            val hit = terms.any { term -> content.contains(term, ignoreCase = true) }
            if (!hit && path.contains("README", ignoreCase = true)) return@forEach
            val name = path.substringAfterLast('/').substringBeforeLast('.').ifBlank { path }
            if (seen.add(name)) {
                result.append("· $path：").append(
                        content.lineSequence().firstOrNull { it.isNotBlank() }
                                ?.take(240)?.replace(Regex("\\s+"), " ") ?: "包含技能脚本与说明"
                ).append('\n')
            }
        }
        return result.toString()
    }

    internal fun terms(value: String): Set<String> {
        val result = LinkedHashSet<String>()
        Regex("[\\p{IsHan}]+|[A-Za-z0-9_-]+").findAll(value.lowercase()).forEach { match ->
            val word = match.value
            if (word.any { it.code in 0x4E00..0x9FFF }) {
                for (length in 2..minOf(4, word.length)) {
                    for (start in 0..word.length - length) result += word.substring(start, start + length)
                }
            } else if (word.length > 1) result += word
        }
        return result
    }

    internal fun relevance(section: String, terms: Set<String>): Int {
        val normalized = section.lowercase()
        return terms.sumOf { term ->
            when {
                normalized.contains(term) && term.length >= 3 -> term.length
                normalized.contains(term) -> 1
                else -> 0
            }
        }
    }
}

/** 通过 Android Keystore 保存 API Key 密文，不把凭据明文放入模块数据仓库。 */
private object AiChatSecret {
    private const val ALIAS = "x.ai.chat.credentials"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(context: Context): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(android.security.keystore.KeyGenParameterSpec.Builder(
                ALIAS, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                        android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    fun encrypt(context: Context, value: String): String {
        if (value.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(context))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return "v1:" + Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    fun decrypt(context: Context, value: String): String {
        if (value.isEmpty()) return ""
        require(value.startsWith("v1:")) { "API Key 密文版本不受支持，请重新填写密钥" }
        val bytes = Base64.decode(value.removePrefix("v1:"), Base64.NO_WRAP)
        require(bytes.size > 12) { "API Key 密文无效，请重新填写密钥" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(context), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }
}

internal object AiChatSkillImport {
    const val MAX_BYTES = 1024 * 1024
    const val MAX_RESOURCE_BYTES = 1024 * 1024
    const val MAX_TOTAL_CHARS = 512_000
    const val MAX_SKILL_RESOURCES = 80

    fun parse(fileName: String, bytes: ByteArray): AiChatSkill {
        require(bytes.size <= MAX_BYTES) { "Skill 文件最大 1 MiB" }
        if (fileName.endsWith(".zip", ignoreCase = true)) {
            val bundle = java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
                val files = LinkedHashMap<String, ByteArray>()
                var expandedBytes = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            expandedBytes += count
                            require(expandedBytes <= MAX_BYTES * 4) { "Skill ZIP 解压内容超过 4 MiB" }
                            if (output.size() + count <= MAX_RESOURCE_BYTES) output.write(buffer, 0, count)
                        }
                        files[entry.name.trimStart('/').replace('\\', '/')] = output.toByteArray()
                    }
                    zip.closeEntry()
                }
                files
            }
            val skillPath = bundle.keys.firstOrNull { it.substringAfterLast('/').equals("SKILL.md", true) }
                    ?: throw IllegalArgumentException("ZIP 内未找到 SKILL.md")
            val entryName = skillPath.substringBeforeLast('/').substringAfterLast('/')
                    .ifBlank { fileName.substringBeforeLast('.') }.ifBlank { "Skill" }
            val resources = buildResources(bundle, skillPath)
            return AiChatSkill(entryName.take(64), skillText(bundle[skillPath] ?: error("SKILL.md 内容缺失")),
                    "zip://$skillPath", resources)
        }
        val entryName = fileName.substringAfterLast('/').substringAfterLast('\\')
                .substringBeforeLast('.').ifBlank { "Skill" }
        return AiChatSkill(entryName.take(64), skillText(bytes), fileName)
    }

    private fun skillText(bytes: ByteArray): String {
        val content = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF").trim()
        require(content.isNotBlank()) { "SKILL.md 内容为空" }
        require(content.length <= AI_CHAT_MAX_SKILL_CHARS) { "单个 Skill 最多 $AI_CHAT_MAX_SKILL_CHARS 字符" }
        return content
    }

    private fun buildResources(bundle: Map<String, ByteArray>, skillPath: String): Map<String, String> {
        val base = skillPath.substringBeforeLast('/').let { if (it.isBlank()) "" else "$it/" }
        val resources = LinkedHashMap<String, String>()
        val wanted = bundle.keys.filter { path ->
            path != skillPath && path.startsWith(base) && isTextResource(path.substringAfterLast('/'))
        }.sortedWith(compareBy<String> { it.count { c -> c == '/' } }.thenBy { it })
        wanted.take(MAX_SKILL_RESOURCES).forEach { path ->
            val text = String(bundle.getValue(path), Charsets.UTF_8).take(MAX_FILE_TEXT_CHARS)
            if (text.isNotBlank()) resources[path] = text
        }
        return resources
    }

    private fun isTextResource(name: String): Boolean {
        val lower = name.lowercase()
        if (lower == "_meta.json" || lower.startsWith("readme")) return true
        return lower.substringAfterLast('.', "") in setOf(
                "md", "json", "txt", "py", "sh", "js", "ts", "yaml", "yml", "toml",
                "ini", "cfg", "sql", "csv", "xml", "html", "css", "rb", "go", "rs",
                "java", "kt", "c", "h", "cpp", "hpp")
    }

    private const val MAX_FILE_TEXT_CHARS = 120_000
}

internal object AiChatMention {
    private val atUserList = Regex("(?is)<atuserlist[^>]*>(.*?)</atuserlist>")

    fun mentionsSelf(content: String?, owner: String): Boolean {
        if (content.isNullOrBlank() || owner.isBlank()) return false
        return atUserList.findAll(content).any { match ->
            val ids = match.groupValues[1]
                    .replace(Regex("(?is)<!\\[CDATA\\[(.*?)]]>"), "$1")
                    .replace(Regex("<[^>]+>"), "")
                    .split(',', ';', '|', '\n', '\r', ' ', '\t')
                    .map(String::trim)
            owner in ids
        }
    }

    fun clean(content: String): String = atUserList.replace(content, "").trim()
}

internal object AiChatRepositoryImport {
    private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    private const val API_ROOT = "https://api.github.com/repos/"

    fun install(input: String): AiChatSkill {
        val uri = java.net.URI(input.trim())
        require(uri.scheme == "https" && uri.host.equals("github.com", true) &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
            "请输入 GitHub 仓库或仓库目录链接"
        }
        val segments = uri.path.trim('/').split('/').filter(String::isNotBlank)
        require(segments.size >= 2) { "GitHub 链接应包含用户名和仓库名" }
        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        require(owner.matches(Regex("[A-Za-z0-9_.-]{1,100}")) && repo.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) {
            "GitHub 仓库链接格式无效"
        }
        val repository = JSONObject(String(get("$API_ROOT$owner/$repo"), Charsets.UTF_8))
        val refType = segments.getOrNull(2)?.takeIf { it == "tree" || it == "blob" }
        val branch = if (refType != null && segments.size >= 4) segments[3]
                else repository.optString("default_branch").ifBlank { "main" }
        val requestedPath = if (refType != null && segments.size > 4) {
            segments.drop(4).joinToString("/")
        } else ""
        val files = files(owner, repo, branch)
        val skillPaths = files.filter { it.substringAfterLast('/').equals("SKILL.md", true) }
        val selectedPath = when {
            requestedPath.endsWith("SKILL.md", true) -> requestedPath
            requestedPath.isNotBlank() -> skillPaths.firstOrNull { it == "$requestedPath/SKILL.md" }
                    ?: skillPaths.firstOrNull { it.startsWith("$requestedPath/") }
            else -> skillPaths.firstOrNull { it == "SKILL.md" } ?: skillPaths.minByOrNull(String::length)
        } ?: error("仓库中未找到 SKILL.md")
        require(requestedPath.isBlank() || selectedPath == requestedPath ||
                selectedPath.startsWith("$requestedPath/")) { "指定目录下未找到 SKILL.md" }
        val file = get("https://raw.githubusercontent.com/$owner/$repo/${encodePath(branch)}/${encodePath(selectedPath)}")
        val skill = AiChatSkillImport.parse("SKILL.md", file)
        return AiChatSkill(repo.take(64), skill.content, "github://$owner/$repo@$branch#$selectedPath")
    }

    fun files(owner: String, repository: String, branch: String): Set<String> {
        val apiTreeUrl = "$API_ROOT$owner/$repository/git/trees/${encodePath(branch)}?recursive=1"
        val tree = JSONObject(String(get(apiTreeUrl), Charsets.UTF_8)).optJSONArray("tree") ?: JSONArray()
        return (0 until tree.length()).mapNotNull { index ->
            tree.optJSONObject(index)?.takeIf { it.optString("type") == "blob" }?.optString("path")
        }.toSet()
    }

    fun resource(owner: String, repository: String, branch: String, path: String): ByteArray =
            get("https://raw.githubusercontent.com/$owner/$repository/${encodePath(branch)}/${encodePath(path)}")

    private fun encodePath(path: String): String = path.split('/').joinToString("/") {
        java.net.URLEncoder.encode(it, Charsets.UTF_8.name()).replace("+", "%20")
    }

    private fun get(address: String): ByteArray {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "X-Android-Skill-Importer")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_RESPONSE_BYTES) { "GitHub 响应超过 4 MiB" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            if (code !in 200..299) throw IllegalStateException("GitHub HTTP $code: ${String(bytes, Charsets.UTF_8).take(300)}")
            return bytes
        } finally {
            connection.disconnect()
        }
    }
}

internal object AiChatApi {
    fun endpoint(input: String, protocol: String): String {
        val uri = java.net.URI(input.trim())
        require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawFragment == null && uri.rawQuery == null) {
            "请输入有效的 HTTP/HTTPS API 地址"
        }
        val suffix = if (protocol == "responses") "/responses" else "/chat/completions"
        var path = uri.path.orEmpty().trimEnd('/')
        path = path.removeSuffix("/chat/completions").removeSuffix("/responses").removeSuffix("/models")
        if (path.isEmpty()) path = "/v1"
        val route = if (path.endsWith("/v1")) suffix else "/v1$suffix"
        return java.net.URI(uri.scheme, null, uri.host, uri.port, path + route, null, null).toString()
    }

    fun modelsEndpoint(input: String): String {
        val uri = java.net.URI(input.trim())
        require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawFragment == null && uri.rawQuery == null) {
            "请输入有效的 HTTP/HTTPS API 地址"
        }
        var path = uri.path.orEmpty().trimEnd('/')
        path = path.removeSuffix("/chat/completions").removeSuffix("/responses").removeSuffix("/models")
        if (path.isEmpty()) path = "/v1"
        val route = if (path.endsWith("/v1")) "/models" else "/v1/models"
        return java.net.URI(uri.scheme, null, uri.host, uri.port, path + route, null, null).toString()
    }

    fun parseModels(body: String): List<String> {
        val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id") }
                .map(String::trim).filter(String::isNotBlank).distinct().sorted()
    }

    fun fetchModels(input: String, key: String): List<String> {
        require(key.isNotBlank()) { "请先填写 API Key" }
        val connection = (URL(modelsEndpoint(input)).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(1_048_576) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("模型列表请求失败（HTTP $code）：${response.take(300)}")
            val models = parseModels(response)
            require(models.isNotEmpty()) { "API 未返回可用模型" }
            return models
        } finally {
            connection.disconnect()
        }
    }
}

/** 指定会话自动对话：调用 OpenAI 兼容 API，Skill 作为系统提示的可替换能力说明。 */
internal class AiChatFeature : Feature {
    override val spec = WeChatFeatures.AI_CHAT
    private data class PendingReply(
            val context: Context,
            val featureContext: com.x.feature.FeatureContext,
            val owner: String,
            val talker: String,
            val message: ChatBinding.MessageInfo
    )

    private val worker = ThreadPoolExecutor(3, 3, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(48),
            { task -> Thread(task, "X-AiChat").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy())
    private val queueLock = Any()
    private val conversationQueues = HashMap<String, java.util.ArrayDeque<PendingReply>>()
    private val scheduledConversations = HashSet<String>()
    private val pendingCount = AtomicInteger()
    @Volatile private var app: Context? = null
    @Volatile private var voiceHost: VoiceHostSend? = null

    override fun install(context: com.x.feature.FeatureContext) {
        val application = requireNotNull(context.appContext).applicationContext
        app = application
        voiceHost = VoiceHostSend(context)
        AiChatSettingsStore.bind(application, SelfAccount.wxid(application))
        TextMessageSender.install(context)
        MessageInsertObserver.subscribe(context, spec.id) { message ->
            if (message.isSend != 0 || message.type and 65535 != 1) return@subscribe
            val talker = message.talker?.takeIf(String::isNotBlank) ?: return@subscribe
            val owner = SelfAccount.wxid(application).takeIf(String::isNotBlank) ?: return@subscribe
            if ((talker.endsWith("@chatroom") || talker.endsWith("@im.chatroom")) &&
                    !AiChatMention.mentionsSelf(message.content, owner)) return@subscribe
            if (!FeatureSwitch.on(context.config, spec.configKey, false)) return@subscribe
            enqueue(PendingReply(application, context, owner, talker, message))
        }
        context.hooks.onRollback {
            worker.purge()
            synchronized(queueLock) { conversationQueues.clear(); scheduledConversations.clear(); pendingCount.set(0) }
            voiceHost = null
            app = null
        }
    }

    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (!enabled) {
            worker.purge()
            synchronized(queueLock) { conversationQueues.clear(); scheduledConversations.clear(); pendingCount.set(0) }
        }
    }

    private fun enqueue(job: PendingReply) {
        var start = false
        var overflow = false
        var queueSize = 0
        synchronized(queueLock) {
            if (pendingCount.get() >= 32) {
                overflow = true
            } else {
                val queue = conversationQueues.getOrPut(job.talker) { java.util.ArrayDeque() }
                queue.addLast(job)
                queueSize = queue.size
                pendingCount.incrementAndGet()
                start = scheduledConversations.add(job.talker)
            }
        }
        if (overflow) {
            AiChatRuntimeStatus.set(job.context, job.owner, "消息队列已满，本条消息未处理")
            return
        }
        AiChatRuntimeStatus.set(job.context, job.owner,
                if (queueSize == 1) "收到新消息，正在生成回复" else "收到新消息，前面还有 ${queueSize - 1} 条待处理")
        if (start) scheduleConversation(job.talker, job.context, job.owner, job)
    }

    private fun scheduleConversation(talker: String, context: Context, owner: String, expected: PendingReply) {
        try {
            worker.execute {
                val job = synchronized(queueLock) {
                    expected.takeIf { conversationQueues[talker]?.peekFirst() === expected }
                }
                var next = false
                try {
                    if (job != null) answer(job)
                } finally {
                    synchronized(queueLock) {
                        val queue = conversationQueues[talker]
                        if (job != null && queue?.peekFirst() === job) {
                            queue.removeFirst()
                            pendingCount.decrementAndGet()
                            if (queue.isEmpty()) {
                                conversationQueues.remove(talker)
                                scheduledConversations.remove(talker)
                            } else {
                                next = true
                            }
                        }
                    }
                }
                if (next) {
                    val nextJob = synchronized(queueLock) { conversationQueues[talker]?.peekFirst() }
                    if (nextJob != null) scheduleConversation(talker, context, owner, nextJob)
                }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            val rejected = synchronized(queueLock) {
                val queue = conversationQueues[talker]
                if (queue?.peekFirst() === expected) {
                    val removed = conversationQueues.remove(talker)?.size ?: 0
                    pendingCount.addAndGet(-removed)
                    scheduledConversations.remove(talker)
                    true
                } else false
            }
            if (rejected) {
                AiChatRuntimeStatus.set(context, owner, "AI 任务过多，当前会话已暂停排队")
            }
            XLog.w(AI_CHAT_TAG, "回复任务被拒绝：${error.javaClass.simpleName}")
        }
    }

    private fun answer(job: PendingReply) {
        val context = job.context
        val featureContext = job.featureContext
        val owner = job.owner
        val talker = job.talker
        val message = job.message
        try {
            if (!active(context, featureContext, owner, talker)) {
                AiChatRuntimeStatus.set(context, owner, "跳过：微信账号、功能开关或会话权限已变化")
                return
            }
            val settings = AiChatSettingsStore.load(context, owner)
            if (talker !in settings.conversations) {
                AiChatRuntimeStatus.set(context, owner, "跳过：当前会话未加入自动回复列表")
                return
            }
            val text = AiChatMention.clean(MessageXml.bodyOf(message.content, message.isSend))
                    .trim().takeIf(String::isNotBlank) ?: return
            val api = AiChatExternalApiSupport.bestMatch(settings.externalApis, text)
            if (api != null) {
                val live = AiChatExternalApiSupport.request(api, text, mediaDirectory(context))
                if (live is AiChatExternalResult.Media) {
                    sendExternalMedia(job, api, live)
                    return
                }
                val response = (live as AiChatExternalResult.Text).value
                if (response.isBlank()) {
                    AiChatRuntimeStatus.set(context, owner, "外部接口「${api.name}」没有返回内容")
                    return
                }
                if (!active(context, featureContext, owner, talker)) return
                recordHistory(owner, talker, text, response)
                val sent = TextMessageSender.send(talker, response.take(AI_CHAT_MAX_REPLY_CHARS)) {
                    active(context, featureContext, owner, talker)
                }
                AiChatRuntimeStatus.set(context, owner,
                        if (sent) "外部接口「${api.name}」已提交回复到微信发送队列"
                        else "外部接口「${api.name}」已返回结果，但微信发送队列未接受")
                return
            }
            if (settings.key.isBlank() || settings.model.isBlank()) {
                AiChatRuntimeStatus.set(context, owner, "未回复：请先配置 API Key 和模型")
                return
            }
            val response = request(settings, owner, talker, text)
            if (response.isBlank() || !active(context, featureContext, owner, talker)) return
            val sent = TextMessageSender.send(talker, response.take(AI_CHAT_MAX_REPLY_CHARS)) {
                active(context, featureContext, owner, talker)
            }
            AiChatRuntimeStatus.set(context, owner, if (sent) "已提交回复到微信发送队列" else "回复已生成，但微信发送队列未接受")
        } catch (error: Exception) {
            val detail = error.message?.replace(Regex("\\s+"), " ")?.take(140)
                    ?: XLog.errorType(error)
            AiChatRuntimeStatus.set(context, owner, "生成失败：$detail")
            XLog.w(AI_CHAT_TAG, "生成回复失败：${XLog.errorType(error)}，$detail")
        }
    }

    private fun mediaDirectory(context: Context): File {
        val directory = File(context.cacheDir, AI_CHAT_MEDIA_DIR)
        if (!directory.isDirectory) directory.mkdirs()
        val now = System.currentTimeMillis()
        try {
            val files = directory.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() }.orEmpty()
            var total = files.sumOf { it.length() }
            files.forEach { file ->
                if (now - file.lastModified() > AI_CHAT_MEDIA_MAX_AGE_MS || total > AI_CHAT_MEDIA_MAX_BYTES) {
                    total -= file.length()
                    file.delete()
                }
            }
        } catch (_: Throwable) {
        }
        return directory
    }

    /** 外部接口返回图片、视频或音频时，按对应通道直接发送到当前会话。 */
    private fun sendExternalMedia(job: PendingReply, api: AiChatExternalApi, media: AiChatExternalResult.Media) {
        val context = job.context
        val owner = job.owner
        val talker = job.talker
        val featureContext = job.featureContext
        when (media.kind) {
            AiChatMediaKind.IMAGE, AiChatMediaKind.VIDEO -> {
                val label = if (media.kind == AiChatMediaKind.IMAGE) "图片" else "视频"
                val sent = VoiceHostSend.onHost {
                    if (!active(context, featureContext, owner, talker)) return@onHost false
                    val activity = XActivity.current() ?: XActivity.anyAlive() ?: return@onHost false
                    if (media.kind == AiChatMediaKind.IMAGE) {
                        RepeatLogic.sendImage(activity, talker, media.file)
                    } else {
                        RepeatLogic.sendVideo(activity, talker, media.file)
                    }
                }
                if (!sent) throw IllegalStateException("当前没有可用聊天页面，${label}未发送")
                AiChatRuntimeStatus.set(context, owner, "外部接口「${api.name}」已提交${label}到微信")
            }
            AiChatMediaKind.AUDIO -> {
                val directory = File(media.file.parentFile, "voice_" + System.currentTimeMillis())
                try {
                    val converted = ApiAudioCodec.convert(media.file, directory, featureContext.loader,
                            check = {
                                if (!active(context, featureContext, owner, talker)) error("回复已取消")
                            },
                            progress = { _, _ -> })
                    val host = requireNotNull(voiceHost) { "语音发送宿主未就绪" }
                    val account = VoiceHostSend.onHost { host.account() }
                    check(account.isNotBlank()) { "当前微信账号不可用" }
                    val work = VoiceHostSend.onHost {
                        if (!active(context, featureContext, owner, talker)) error("回复已取消")
                        host.prepare(account, talker, converted.silk.absolutePath, "silk_", converted.duration, true) {
                            active(context, featureContext, owner, talker)
                        }
                    }
                    val outcome = VoiceSendOperation.run(work)
                    if (!outcome.queued) throw IllegalStateException(outcome.error?.message ?: "语音提交失败")
                    AiChatRuntimeStatus.set(context, owner, "外部接口「${api.name}」已提交语音到微信")
                } finally {
                    try { directory.deleteRecursively() } catch (_: Throwable) { }
                    try { media.file.delete() } catch (_: Throwable) { }
                }
            }
        }
    }

    private fun active(context: Context, featureContext: com.x.feature.FeatureContext, owner: String, talker: String): Boolean =
            SelfAccount.wxid(context) == owner && featureContext.hooks.isActive &&
                    FeatureSwitch.on(featureContext.config, spec.configKey, false) &&
                    runCatching { HostWriteRuntime.current()?.conversationAllowed(owner, talker) == true }
                            .getOrDefault(false)

    private fun request(settings: AiChatSettings, owner: String, talker: String, text: String): String {
        val endpoint = AiChatApi.endpoint(settings.endpoint, settings.protocol)
        val prefs = AccountData.preferences(requireNotNull(app), AI_CHAT_NAMESPACE, owner)
        val historyKey = "history_" + java.security.MessageDigest.getInstance("SHA-256")
                .digest(talker.toByteArray()).joinToString("") { "%02x".format(it) }
        val history = runCatching { JSONArray(prefs.getString(historyKey, "[]").orEmpty()) }.getOrDefault(JSONArray())
            val system = AiChatPrompt.system(settings, text,
                    if (settings.skillRetrieval) AiChatRepository.snapshot(settings.skills, text).orEmpty() else "",
                    if (settings.skillRetrieval) AiChatRepository.retrieve(settings.skills, text) else "")
            val skilledReply = system.contains("[相关技能：") || system.contains("[远程 Skill")
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        (maxOf(0, history.length() - AI_CHAT_MAX_HISTORY)..history.length() - 1).forEach { index ->
            if (index >= 0) messages.put(history.getJSONObject(index))
        }
        messages.put(JSONObject().put("role", "user").put("content", text.take(6000)))
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer ${settings.key}")
        }
        try {
            val requestBody = if (settings.protocol == "responses") {
                val input = JSONArray()
                for (index in 1 until messages.length()) input.put(messages.getJSONObject(index))
                JSONObject().put("model", settings.model).put("instructions", system)
                        .put("input", input).put("max_output_tokens", if (skilledReply) 1400 else 700)
            } else {
                JSONObject().put("model", settings.model).put("messages", messages)
                        .put("temperature", 0.7).put("max_tokens", if (skilledReply) 1200 else 700)
            }
            val body = requestBody.toString().toByteArray(Charsets.UTF_8)
            val startedAt = System.nanoTime()
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(256_000) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("API HTTP $code: ${responseBody.take(300)}")
            val root = JSONObject(responseBody)
            var reply = if (settings.protocol == "responses") {
                root.optString("output_text").takeIf(String::isNotBlank) ?: buildString {
                    val output = root.optJSONArray("output") ?: JSONArray()
                    for (i in 0 until output.length()) {
                        val content = output.optJSONObject(i)?.optJSONArray("content") ?: continue
                        for (j in 0 until content.length()) {
                            val item = content.optJSONObject(j) ?: continue
                            if (item.optString("type") in setOf("output_text", "text")) {
                                append(item.optString("text"))
                            }
                        }
                    }
                }
            } else {
                root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content")?.let { value ->
                    if (value is String) value else (value as? JSONArray)?.let { array ->
                        (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("text") }
                                .filter(String::isNotBlank).joinToString("\n")
                    }
                }.orEmpty()
            }.trim()
            require(reply.isNotBlank()) { "API 没有返回文本回复" }
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            XLog.i(AI_CHAT_TAG, "API 回复完成：${elapsed} ms")
            AiChatRuntimeStatus.set(requireNotNull(app), owner, "模型已返回，${elapsed / 1000.0} 秒；准备发送")
            recordHistory(owner, talker, text, reply)
            return reply
        } finally {
            connection.disconnect()
        }
    }

    private fun recordHistory(owner: String, talker: String, text: String, reply: String) {
        val context = requireNotNull(app)
        val prefs = AccountData.preferences(context, AI_CHAT_NAMESPACE, owner)
        val historyKey = "history_" + java.security.MessageDigest.getInstance("SHA-256")
                .digest(talker.toByteArray()).joinToString("") { "%02x".format(it) }
        val history = runCatching { JSONArray(prefs.getString(historyKey, "[]").orEmpty()) }
                .getOrDefault(JSONArray())
        synchronized(AiChatFeature::class.java) {
            history.put(JSONObject().put("role", "user").put("content", text.take(6000)))
            history.put(JSONObject().put("role", "assistant").put("content", reply.take(AI_CHAT_MAX_REPLY_CHARS)))
            val kept = JSONArray()
            for (index in maxOf(0, history.length() - AI_CHAT_MAX_HISTORY)..history.length() - 1) {
                if (index >= 0) kept.put(history.get(index))
            }
            prefs.edit().putString(historyKey, kept.toString()).apply()
        }
    }

}
