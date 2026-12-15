package com.x.ai

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.x.diagnostics.MemoryPreferences
import org.junit.Assert.*
import org.junit.Test

class AiStoreProviderTest {
    private class TestCipher : AiCredentialCipher {
        override fun encrypt(value: String) = "sealed:$value"
        override fun decrypt(value: String): String {
            require(value.startsWith("sealed:"))
            return value.removePrefix("sealed:")
        }
    }

    private class MemoryContext : ContextWrapper(null) {
        private val files = HashMap<String, MemoryPreferences>()
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                files.getOrPut(name) { MemoryPreferences() }
    }

    private fun options(model: String = "", key: String = "api-secret", endpoint: String = "https://example.test/v1") =
            AiOptions(endpoint, key, model)

    private fun store(context: Context = MemoryContext(), preferences: SharedPreferences = MemoryPreferences()) =
            AiStore(context, TestCipher(), preferences)

    @Test
    fun `provider switching preserves independent capability routes and credentials`() {
        val store = store()
        store.saveProfile("first", "第一个", options("chat-1", "secret-one"), listOf(AiModel("chat-1")))
        store.saveProfile("second", "第二个", options("summary-2", "secret-two"),
                listOf(AiModel("summary-2", declaredCapabilities = setOf(AiCapability.SUMMARY))))
        store.saveRoutes(mapOf(
                AiCapability.CHAT to AiModelRoute("first", "chat-1"),
                AiCapability.SUMMARY to AiModelRoute("second", "summary-2")))
        store.selectProfile("second")

        assertEquals("second", store.activeProfile()!!.id)
        assertEquals("secret-one", store.resolve(AiCapability.CHAT).profile.settings.key)
        assertEquals("chat-1", store.resolve(AiCapability.CHAT).model.id)
        assertEquals("secret-two", store.resolve(AiCapability.SUMMARY).profile.settings.key)
        assertEquals("summary-2", store.resolve(AiCapability.SUMMARY).model.id)
    }

    @Test
    fun `saving a service draft does not change the active service and deletion clears its routes`() {
        val store = store()
        store.saveProfile("first", "第一个", options("chat-1"), listOf(AiModel("chat-1")))
        store.saveProfile("second", "第二个", options("chat-2"), listOf(AiModel("chat-2")), activate = false)
        assertEquals("first", store.activeProfile()!!.id)

        store.saveRoutes(mapOf(AiCapability.CHAT to AiModelRoute("second", "chat-2")))
        store.selectProfile("second")
        store.deleteProfile("second")

        assertEquals("first", store.activeProfile()!!.id)
        assertTrue(store.routes().isEmpty())
    }

    @Test
    fun `explicit route does not require capability metadata and verification remains separate`() {
        val store = store()
        val model = AiModel("chat", declaredCapabilities = setOf(AiCapability.CHAT))
        store.saveProfile("p", "接口", options("chat"), listOf(model))

        store.saveRoutes(mapOf(AiCapability.IMAGE_GENERATION to AiModelRoute("p", "chat")))
        assertEquals("chat", store.resolve(AiCapability.IMAGE_GENERATION).model.id)
        store.markModelTested("p", "chat", setOf(AiCapability.CHAT))
        val saved = store.profiles().single().models.single()
        assertEquals(setOf(AiCapability.CHAT), saved.declaredCapabilities)
        assertEquals(setOf(AiCapability.CHAT), saved.verifiedCapabilities)
        assertThrows(IllegalArgumentException::class.java) {
            store.markModelTested("p", "chat", setOf(AiCapability.SUMMARY))
        }
    }

    @Test
    fun `provider model catalog contains only ids returned by the service`() {
        val store = store()
        val kind = AiProviderKind.OPENAI_COMPATIBLE
        assertTrue(store.mergeModels("mimo", emptyList(), kind).isEmpty())
        val models = store.mergeModels("mimo", listOf("remote-model"), kind)
        val chosen = models.single()
        store.saveProfile("mimo", "兼容接口", options(chosen.id, "mimo-secret", "https://mimo.example/v1"), models, kind)
        store.saveRoutes(mapOf(AiCapability.CHAT to AiModelRoute("mimo", chosen.id)))

        assertEquals(listOf("remote-model"), models.map { it.id })
        assertEquals(kind, store.resolve(AiCapability.CHAT).profile.kind)
        assertEquals(chosen.id, store.resolve(AiCapability.CHAT).model.id)
        assertTrue(AiProviderRouter().supports(kind, AiCapability.CHAT))
        assertTrue(AiProviderRouter().supports(kind, AiCapability.IMAGE_GENERATION))
        assertTrue(AiProviderRouter().supports(kind, AiCapability.AUDIO_GENERATION))
        assertTrue(AiProviderRouter().supports(kind, AiCapability.VIDEO_GENERATION))
    }

    @Test
    fun `non text capabilities require explicit routes and speech allows default voice`() {
        val store = store()
        store.saveProfile("p", "接口", options("chat"), listOf(AiModel("chat"), AiModel("video-model")))
        assertThrows(IllegalStateException::class.java) { store.resolve(AiCapability.IMAGE_GENERATION) }
        assertThrows(IllegalStateException::class.java) { store.resolve(AiCapability.AUDIO_GENERATION) }
        assertThrows(IllegalStateException::class.java) { store.resolve(AiCapability.VIDEO_GENERATION) }
        assertTrue(AiCapability.AUDIO_GENERATION !in store.configuredRoutes())
        assertTrue(AiCapability.VIDEO_GENERATION !in store.configuredRoutes())

        store.saveRoutes(mapOf(
                AiCapability.AUDIO_GENERATION to AiModelRoute("p", ""),
                AiCapability.VIDEO_GENERATION to AiModelRoute("p", "video-model")))
        val speech = store.resolve(AiCapability.AUDIO_GENERATION)
        assertEquals("", speech.model.id)
        assertEquals("p", speech.profile.id)
        assertEquals("video-model", store.resolve(AiCapability.VIDEO_GENERATION).model.id)
        assertThrows(IllegalStateException::class.java) {
            store.saveRoutes(mapOf(AiCapability.VIDEO_GENERATION to AiModelRoute("p", "")))
        }
    }

    @Test
    fun `缺少可选字段的服务配置仍可读取`() {
        val preferences = MemoryPreferences()
        preferences.edit()
                .putString("api_profiles", """[{"id":"legacy","kind":"CUSTOM","models":[{"id":"model-a"}]}]""")
                .commit()
        val profile = store(preferences = preferences).profiles().single()
        assertEquals("legacy", profile.id)
        assertEquals("AI 接口", profile.name)
        assertEquals(AiProviderKind.OPENAI_COMPATIBLE, profile.kind)
        assertEquals(AiFormat.RESPONSES, profile.settings.format)
        assertEquals("model-a", profile.models.single().id)
        assertEquals("", profile.defaultModelId)
    }

    @Test
    fun `OpenAI兼容服务默认使用 Responses 请求格式`() {
        assertEquals(AiFormat.RESPONSES, AiProviderKind.OPENAI_COMPATIBLE.defaultFormat)
    }

    @Test fun `通用接口校验失败时不提交已准备的 AI 接口`() {
        val preferences = MemoryPreferences()
        val target = store(preferences = preferences)
        val api = com.x.api.ApiStore(MemoryContext(), TestCipher(), preferences)
        val editor = preferences.edit()
        val source = store()
        source.saveProfile("new", "服务", options(), emptyList())
        assertEquals(1, target.stageImport(source.exportConfig(), editor))
        val invalid = kotlinx.serialization.json.Json.parseToJsonElement("""{"profiles":[null]}""")
        assertThrows(IllegalArgumentException::class.java) {
            api.stageImport(invalid as kotlinx.serialization.json.JsonObject, editor)
        }
        assertTrue(preferences.all.isEmpty())
    }

    @Test fun `接口配置只导出服务信息并清空模型与路由`() {
        val source = store()
        source.saveProfile("p", "接口", options("chat", "plain-secret"),
                listOf(AiModel("chat", declaredCapabilities = setOf(AiCapability.CHAT))))
        source.saveRoutes(mapOf(AiCapability.CHAT to AiModelRoute("p", "chat")))
        val document = source.exportConfig()
        val text = document.toString()
        assertTrue(text.contains("plain-secret"))
        assertFalse(text.contains("sealed:"))
        assertNull(document["routes"])
        assertFalse(text.contains("\"models\""))

        val target = store()
        assertEquals(1, target.importConfig(document))
        val imported = target.profile("p")!!
        assertEquals("plain-secret", imported.settings.key)
        assertEquals("https://example.test/v1", imported.settings.address)
        assertTrue(imported.models.isEmpty())
        assertTrue(target.routes().isEmpty())
        assertThrows(IllegalStateException::class.java) { target.resolve(AiCapability.CHAT) }
    }

    @Test fun `默认模型跟随服务且保留同服务和跨服务显式路由`() {
        val store = store()
        val models = listOf(AiModel("chat"), AiModel("summary"), AiModel("image"))
        val routes = mapOf(AiCapability.SUMMARY to AiModelRoute("p", "summary"),
                AiCapability.IMAGE_GENERATION to AiModelRoute("p", "image"))
        store.saveProfile("p", "接口", options("chat"), models, explicitRoutes = routes)
        store.saveProfile("p", "接口", options("new"), models)
        assertEquals("new", store.resolve(AiCapability.CHAT).model.id)
        assertEquals(routes, store.routes())
        store.saveProfile("b", "第二个", options("other"), emptyList())
        assertEquals("other", store.resolve(AiCapability.CHAT).model.id)
        assertEquals("summary", store.resolve(AiCapability.SUMMARY).model.id)
        assertEquals("image", store.resolve(AiCapability.IMAGE_GENERATION).model.id)
    }

    @Test fun `多服务模型草稿一起提交且密钥保持原值`() {
        val store = store()
        store.saveProfile("a", "甲", options("m1"), listOf(AiModel("m2")))
        store.saveProfile("b", "乙", options("m3"), listOf(AiModel("m4")))
        val key = store.profile("b")!!.settings.key
        val drafts = store.profiles().map { it.copy(defaultModelId = if (it.id == "a") "m2" else "m4") }
        val before = store.snapshot()
        assertThrows(IllegalStateException::class.java) {
            store.saveSelections("a", drafts, mapOf(AiCapability.SUMMARY to AiModelRoute("b", "removed")))
        }
        assertEquals(before, store.snapshot())
        store.saveSelections("a", drafts, mapOf(AiCapability.SUMMARY to AiModelRoute("b", "m3")))
        assertEquals("m2", store.resolve(AiCapability.CHAT).model.id)
        assertEquals("m3", store.resolve(AiCapability.SUMMARY).model.id)
        assertEquals("m4", store.profile("b")!!.defaultModelId)
        assertEquals(key, store.profile("b")!!.settings.key)
    }

    @Test fun `无效路由不提交服务或模型`() {
        val store = store()
        store.saveProfile("p", "原接口", options("chat"), emptyList())
        val before = store.snapshot()
        assertThrows(IllegalStateException::class.java) {
            store.saveProfile("p", "新接口", options("new"), emptyList(),
                    explicitRoutes = mapOf(AiCapability.SUMMARY to AiModelRoute("p", "missing")))
        }
        assertEquals(before, store.snapshot())
    }

    @Test fun `保存时填写的模型会加入模型列表`() {
        val store = store()
        store.saveProfile("p", "接口", options("manual-model"), emptyList())
        assertEquals(listOf("manual-model"), store.profiles().single().models.map { it.id })
    }
}
