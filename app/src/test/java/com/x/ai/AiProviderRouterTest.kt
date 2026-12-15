package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiProviderRouterTest {
    private class FakeProvider : AiProvider {
        override val kind = AiProviderKind.OPENAI_COMPATIBLE
        override val capabilities = setOf(AiCapability.CHAT, AiCapability.SUMMARY)
        var usedCapability: AiCapability? = null
        var usedModel: String? = null
        var usedOutputBudget: Int? = null
        override fun models(call: AiCall, settings: AiProviderSettings) = listOf(AiModel("chat-model"))
        override fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability,
                              task: AiTask, input: String, prompt: String, instruction: String, maxOutputTokens: Int?,
                              images: List<ByteArray>, tools: Boolean, allowTruncated: Boolean): String {
            usedCapability = capability
            usedModel = model.id
            usedOutputBudget = maxOutputTokens
            return "generated"
        }
    }

    @Test
    fun `capability route selects its provider model and invokes only supported adapter`() {
        val provider = FakeProvider()
        val router = AiProviderRouter(listOf(provider))
        val profile = AiProviderProfile("openai", "兼容接口", provider.kind,
                AiProviderSettings("https://example.test/v1", "secret"),
                listOf(AiModel("summary-model", declaredCapabilities = setOf(AiCapability.SUMMARY))))

        assertEquals("generated", router.generate(profile, AiModelRoute("openai", "summary-model"),
                AiCapability.SUMMARY, AiCall(), AiTask.SUMMARY, "transcript", maxOutputTokens = 3072))
        assertEquals(AiCapability.SUMMARY, provider.usedCapability)
        assertEquals("summary-model", provider.usedModel)
        assertEquals(3072, provider.usedOutputBudget)
        assertFalse(router.supports(provider.kind, AiCapability.IMAGE_GENERATION))
    }

    @Test
    fun `speech and video routes dispatch to provider including default voice model`() {
        val mediaProvider = object : AiProvider {
            override val kind = AiProviderKind.OPENAI_COMPATIBLE
            override val capabilities = setOf(AiCapability.CHAT, AiCapability.SUMMARY,
                    AiCapability.AUDIO_GENERATION, AiCapability.VIDEO_GENERATION)
            var speechModel: String? = null
            var videoModel: String? = null
            override fun models(call: AiCall, settings: AiProviderSettings) = emptyList<AiModel>()
            override fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability,
                                  task: AiTask, input: String, prompt: String, instruction: String, maxOutputTokens: Int?,
                                  images: List<ByteArray>, tools: Boolean, allowTruncated: Boolean) = "text"
            override fun speech(call: AiCall, settings: AiProviderSettings, model: AiModel, input: String): ByteArray {
                speechModel = model.id
                return input.toByteArray()
            }
            override fun video(call: AiCall, settings: AiProviderSettings, model: AiModel, prompt: String): ByteArray {
                videoModel = model.id
                return prompt.toByteArray()
            }
        }
        val router = AiProviderRouter(listOf(mediaProvider))
        val profile = AiProviderProfile("p", "接口", AiProviderKind.OPENAI_COMPATIBLE,
                AiProviderSettings("https://example.test/v1", "secret"),
                listOf(AiModel("voice"), AiModel("video-kling")), "voice")
        assertTrue(router.supports(profile.kind, AiCapability.AUDIO_GENERATION))
        assertTrue(router.supports(profile.kind, AiCapability.VIDEO_GENERATION))
        assertEquals("你好", router.generateSpeech(profile, AiModelRoute("p", ""), AiCall(), "你好").decodeToString())
        assertEquals("", mediaProvider.speechModel)
        assertEquals("画面", router.generateVideo(profile, AiModelRoute("p", "video-kling"), AiCall(), "画面").decodeToString())
        assertEquals("video-kling", mediaProvider.videoModel)
    }

    @Test
    fun `unsupported capability and disabled model fail before provider request`() {
        val provider = FakeProvider()
        val router = AiProviderRouter(listOf(provider))
        val disabled = AiProviderProfile("openai", "兼容接口", provider.kind,
                AiProviderSettings("https://example.test/v1", "secret"),
                listOf(AiModel("model", enabled = false)))

        assertThrows(IllegalArgumentException::class.java) {
            router.generate(disabled, AiModelRoute("openai", "model"), AiCapability.CHAT, AiCall(), AiTask.REPLY, "question")
        }
        assertThrows(IllegalArgumentException::class.java) {
            router.generate(disabled, AiModelRoute("openai", "model"), AiCapability.IMAGE_GENERATION, AiCall(), AiTask.READ, "text")
        }
        assertNull(provider.usedModel)
    }

    @Test
    fun `changing default model preserves routes explicitly assigned to other providers`() {
        val configured = mapOf(
                AiCapability.CHAT to AiModelRoute("chat-provider", "old-chat"),
                AiCapability.SUMMARY to AiModelRoute("summary-provider", "summary"))

        assertEquals(mapOf(
                AiCapability.CHAT to AiModelRoute("chat-provider", "new-chat"),
                AiCapability.SUMMARY to AiModelRoute("summary-provider", "summary")),
                AiRouteSelection.defaultModelChanged(configured, "chat-provider", "new-chat"))
        assertEquals(configured, AiRouteSelection.defaultModelChanged(configured, "unused-provider", "new-model"))
    }

    @Test fun `changing text default preserves image route in the same provider`() {
        val routes = mapOf(AiCapability.CHAT to AiModelRoute("p", "chat"),
                AiCapability.IMAGE_GENERATION to AiModelRoute("p", "image"))
        val changed = AiRouteSelection.defaultModelChanged(routes, "p", "new-chat")
        assertEquals("new-chat", changed[AiCapability.CHAT]?.modelId)
        assertEquals(routes[AiCapability.IMAGE_GENERATION], changed[AiCapability.IMAGE_GENERATION])
    }
}
