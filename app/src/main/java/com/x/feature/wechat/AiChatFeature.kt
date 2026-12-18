package com.x.feature.wechat

import android.content.Context
import android.util.Base64
import com.x.core.XLog
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.host.SelfAccount
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val AI_CHAT_TAG = "X/AiChat"
private const val AI_CHAT_NAMESPACE = "x_ai_chat"
private const val AI_CHAT_KEY = "ai_chat_settings"
private const val AI_CHAT_MAX_SKILL_CHARS = 32_000
private const val AI_CHAT_MAX_HISTORY = 12
private const val AI_CHAT_MAX_REPLY_CHARS = 2_000

internal data class AiChatSkill(val name: String, val content: String)

internal data class AiChatSettings(
        val endpoint: String = "https://api.openai.com/v1/chat/completions",
        val key: String = "",
        val model: String = "",
        val prompt: String = "你是微信聊天助手。像普通微信用户一样自然、简洁地回答，结合上下文，不确定时明确说明。",
        val conversations: Set<String> = emptySet(),
        val skills: List<AiChatSkill> = emptyList()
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
                    key = AiChatSecret.decrypt(context, root.optString("key")),
                    model = root.optString("model"),
                    prompt = root.optString("prompt", AiChatSettings().prompt),
                    conversations = (root.optJSONArray("conversations") ?: JSONArray()).toStringSet(),
                    skills = (0 until skills.length()).mapNotNull { index ->
                        val item = skills.optJSONObject(index) ?: return@mapNotNull null
                        AiChatSkill(item.optString("name"), item.optString("content"))
                    }.filter { it.name.isNotBlank() && it.content.isNotBlank() }.take(20)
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
        require(value.skills.size <= 20 && value.skills.sumOf { it.content.length } <= AI_CHAT_MAX_SKILL_CHARS)
        val json = JSONObject()
                .put("endpoint", value.endpoint.trim())
                .put("key", AiChatSecret.encrypt(context, value.key.trim()))
                .put("model", value.model.trim())
                .put("prompt", value.prompt.trim())
                .put("conversations", JSONArray(value.conversations.toList()))
                .put("skills", JSONArray().apply {
                    value.skills.forEach { put(JSONObject().put("name", it.name).put("content", it.content)) }
                }).toString()
        check(AccountData.preferences(context, AI_CHAT_NAMESPACE, account).edit().putString(AI_CHAT_KEY, json).commit()) {
            "智能对话设置保存失败"
        }
    }

    private fun JSONArray.toStringSet(): Set<String> =
            (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }.toSet()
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

    fun parse(fileName: String, bytes: ByteArray): AiChatSkill {
        require(bytes.size <= MAX_BYTES) { "Skill 文件最大 1 MiB" }
        val entryName: String
        val content: String
        if (fileName.endsWith(".zip", ignoreCase = true)) {
            val entries = java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
                val found = ArrayList<Pair<String, ByteArray>>()
                var expandedBytes = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val isSkill = !entry.isDirectory && entry.name.substringAfterLast('/').equals("SKILL.md", true)
                    val output = if (isSkill) java.io.ByteArrayOutputStream() else null
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        expandedBytes += count
                        require(expandedBytes <= MAX_BYTES * 4) { "Skill ZIP 解压内容超过 4 MiB" }
                        if (output != null) {
                            require(output.size() + count <= MAX_BYTES) { "SKILL.md 文件最大 1 MiB" }
                            output.write(buffer, 0, count)
                        }
                    }
                    if (output != null) found += entry.name to output.toByteArray()
                    zip.closeEntry()
                }
                found
            }
            val selected = entries.firstOrNull { it.first.substringAfterLast('/') == "SKILL.md" }
                    ?: entries.firstOrNull() ?: error("ZIP 内未找到 SKILL.md")
            entryName = selected.first.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Skill" }
            content = String(selected.second, Charsets.UTF_8)
        } else {
            entryName = fileName.substringAfterLast('/').substringAfterLast('\\')
                    .substringBeforeLast('.').ifBlank { "Skill" }
            content = String(bytes, Charsets.UTF_8)
        }
        val normalized = content.removePrefix("\uFEFF").trim()
        require(normalized.isNotBlank()) { "SKILL.md 内容为空" }
        require(normalized.length <= AI_CHAT_MAX_SKILL_CHARS) { "单个 Skill 最多 $AI_CHAT_MAX_SKILL_CHARS 字符" }
        return AiChatSkill(entryName.take(64), normalized)
    }
}

/** 指定会话自动对话：调用 OpenAI Chat Completions API，Skill 作为系统提示的可替换能力说明。 */
internal class AiChatFeature : Feature {
    override val spec = WeChatFeatures.AI_CHAT
    private val worker = ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(24),
            { task -> Thread(task, "X-AiChat").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardOldestPolicy())
    @Volatile private var app: Context? = null

    override fun install(context: com.x.feature.FeatureContext) {
        val application = requireNotNull(context.appContext).applicationContext
        app = application
        TextMessageSender.install(context)
        MessageInsertObserver.subscribe(context, spec.id) { message ->
            if (message.isSend != 0 || message.type and 65535 != 1) return@subscribe
            val talker = message.talker?.takeIf(String::isNotBlank) ?: return@subscribe
            val owner = SelfAccount.wxid(application).takeIf(String::isNotBlank) ?: return@subscribe
            if (!FeatureSwitch.on(context.config, spec.configKey, false)) return@subscribe
            worker.execute { answer(application, context, owner, talker, message) }
        }
        context.hooks.onRollback { worker.purge(); app = null }
    }

    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (!enabled) worker.purge()
    }

    private fun answer(context: Context, featureContext: com.x.feature.FeatureContext, owner: String,
                       talker: String, message: ChatBinding.MessageInfo) {
        try {
            if (!active(context, featureContext, owner, talker)) return
            val settings = AiChatSettingsStore.load(context, owner)
            if (talker !in settings.conversations || settings.key.isBlank() || settings.model.isBlank()) return
            val text = MessageXml.groupPrefix(message.content, message.isSend).orEmpty()
                    .substringAfter('\n', MessageXml.groupPrefix(message.content, message.isSend).orEmpty())
                    .trim().takeIf(String::isNotBlank) ?: return
            val response = request(settings, owner, talker, text)
            if (response.isBlank() || !active(context, featureContext, owner, talker)) return
            TextMessageSender.send(talker, response.take(AI_CHAT_MAX_REPLY_CHARS)) {
                active(context, featureContext, owner, talker)
            }
        } catch (error: Exception) {
            XLog.w(AI_CHAT_TAG, "生成回复失败：${XLog.errorType(error)}")
        }
    }

    private fun active(context: Context, featureContext: com.x.feature.FeatureContext, owner: String, talker: String): Boolean =
            SelfAccount.wxid(context) == owner && featureContext.hooks.isActive &&
                    FeatureSwitch.on(featureContext.config, spec.configKey, false) &&
                    runCatching { HostWriteRuntime.current()?.conversationAllowed(owner, talker) == true }
                            .getOrDefault(false)

    private fun request(settings: AiChatSettings, owner: String, talker: String, text: String): String {
        val endpoint = chatEndpoint(settings.endpoint)
        val prefs = AccountData.preferences(requireNotNull(app), AI_CHAT_NAMESPACE, owner)
        val historyKey = "history_" + java.security.MessageDigest.getInstance("SHA-256")
                .digest(talker.toByteArray()).joinToString("") { "%02x".format(it) }
        val history = runCatching { JSONArray(prefs.getString(historyKey, "[]").orEmpty()) }.getOrDefault(JSONArray())
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt(settings)))
        (maxOf(0, history.length() - AI_CHAT_MAX_HISTORY)..history.length() - 1).forEach { index ->
            if (index >= 0) messages.put(history.getJSONObject(index))
        }
        messages.put(JSONObject().put("role", "user").put("content", text.take(6000)))
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer ${settings.key}")
        }
        try {
            val body = JSONObject().put("model", settings.model).put("messages", messages)
                    .put("temperature", 0.7).put("max_tokens", 1200).toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(256_000) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("API HTTP $code: ${responseBody.take(300)}")
            val reply = JSONObject(responseBody).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.opt("content")?.let { value ->
                        if (value is String) value else (value as? JSONArray)?.let { array ->
                            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("text") }
                                    .filter(String::isNotBlank).joinToString("\n")
                        }
                    }.orEmpty().trim()
            require(reply.isNotBlank()) { "API 没有返回文本回复" }
            synchronized(AiChatFeature::class.java) {
                history.put(JSONObject().put("role", "user").put("content", text.take(6000)))
                history.put(JSONObject().put("role", "assistant").put("content", reply.take(AI_CHAT_MAX_REPLY_CHARS)))
                val kept = JSONArray()
                for (index in maxOf(0, history.length() - AI_CHAT_MAX_HISTORY)..history.length() - 1) {
                    if (index >= 0) kept.put(history.get(index))
                }
                prefs.edit().putString(historyKey, kept.toString()).apply()
            }
            return reply
        } finally {
            connection.disconnect()
        }
    }

    private fun systemPrompt(settings: AiChatSettings): String = buildString {
        append(settings.prompt.ifBlank { AiChatSettings().prompt })
        settings.skills.forEach { skill ->
            append("\n\n[Skill: ").append(skill.name).append("]\n")
            append(skill.content.take(AI_CHAT_MAX_SKILL_CHARS))
        }
        append("\n\n只根据可用信息回答，不得声称执行了未提供的操作或工具。回复使用纯文本。")
    }.take(AI_CHAT_MAX_SKILL_CHARS * 2)

    private fun chatEndpoint(input: String): String {
        val url = java.net.URI(input.trim())
        require(url.scheme in setOf("https", "http") && !url.host.isNullOrBlank() &&
                url.rawUserInfo == null && url.rawFragment == null && url.rawQuery == null) {
            "请输入有效的 HTTP/HTTPS Chat Completions 地址"
        }
        val path = url.path.orEmpty().trimEnd('/')
        return when {
            path.endsWith("/chat/completions") -> input.trim()
            path.endsWith("/v1") -> input.trimEnd('/') + "/chat/completions"
            path.isEmpty() -> input.trimEnd('/') + "/v1/chat/completions"
            else -> input.trimEnd('/') + "/chat/completions"
        }
    }
}
