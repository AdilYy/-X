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
                              task: AiTask, input: String, prompt: String, instruction: String, maxOutputTokens: Int?): String {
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
        assertFalse(router.supports(provider.kind, AiCapability.TTS))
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
            router.generate(disabled, AiModelRoute("openai", "model"), AiCapability.TTS, AiCall(), AiTask.READ, "text")
        }
        assertNull(provider.usedModel)
    }

    @Test
    fun `model capability declaration and generation test state stay distinct`() {
        val model = AiModel("text-model")
        assertEquals(AiCapabilityStatus.DECLARED, model.status(AiCapability.CHAT))
        assertEquals(AiCapabilityStatus.UNSUPPORTED, model.status(AiCapability.TTS))
        assertEquals(AiCapabilityStatus.VERIFIED,
                model.copy(verifiedCapabilities = setOf(AiCapability.CHAT)).status(AiCapability.CHAT))
        assertEquals(AiCapabilityStatus.UNSUPPORTED,
                model.copy(declaredCapabilities = setOf(AiCapability.CHAT), verifiedCapabilities = setOf(AiCapability.SUMMARY))
                        .status(AiCapability.SUMMARY))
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
}
