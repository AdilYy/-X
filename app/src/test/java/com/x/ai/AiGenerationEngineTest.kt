package com.x.ai

import org.junit.Assert.*
import org.junit.Test

class AiGenerationEngineTest {
    private class Routes : AiRouteRepository {
        var value = "legacy"
        var normalize = true
        val profile = AiProviderProfile("p", "接口", AiProviderKind.OPENAI_COMPATIBLE,
                AiProviderSettings("https://example.test/v1", "secret"), listOf(AiModel("model")), "model")

        override fun snapshot() = listOf(value)
        override fun resolve(capability: AiCapability): AiResolvedRoute {
            if (normalize) { value = "normalized"; normalize = false }
            return AiResolvedRoute(profile, profile.models.single(), AiModelRoute("p", "model"))
        }
    }

    private class Provider(private val afterGenerate: () -> Unit = {}) : AiProvider {
        override val kind = AiProviderKind.OPENAI_COMPATIBLE
        override val capabilities = setOf(AiCapability.CHAT, AiCapability.SUMMARY)
        override fun models(call: AiCall, settings: AiProviderSettings) = emptyList<AiModel>()
        override fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability,
                              task: AiTask, input: String, prompt: String, instruction: String, maxOutputTokens: Int?,
                              images: List<ByteArray>, tools: Boolean): String {
            afterGenerate()
            return "ok"
        }
    }

    @Test
    fun `route normalization during prepare is captured before generating`() {
        val routes = Routes()
        val engine = AiGenerationEngine(routes, AiProviderRouter(listOf(Provider())))

        val session = engine.prepare(AiCapability.CHAT)
        assertEquals(listOf("normalized"), session.snapshot)
        assertEquals("ok", engine.generate(session, AiCall(), AiTask.REPLY, "hello"))
    }

    @Test
    fun `configuration changes during generation discard the result`() {
        val routes = Routes().apply { normalize = false }
        val provider = Provider { routes.value = "changed" }
        val engine = AiGenerationEngine(routes, AiProviderRouter(listOf(provider)))
        val session = engine.prepare(AiCapability.CHAT)

        assertThrows(IllegalStateException::class.java) {
            engine.generate(session, AiCall(), AiTask.REPLY, "hello")
        }
    }
}
