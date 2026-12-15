package com.x.ai

/** AI 协议适配器。 */
internal interface AiProvider {
    val kind: AiProviderKind
    val capabilities: Set<AiCapability>
    fun models(call: AiCall, settings: AiProviderSettings): List<AiModel>
    fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability, task: AiTask,
                 input: String, prompt: String = "", instruction: String = task.instruction, maxOutputTokens: Int? = null,
                 images: List<ByteArray> = emptyList(), tools: Boolean = false, allowTruncated: Boolean = false): String
    fun speech(call: AiCall, settings: AiProviderSettings, model: AiModel, input: String): ByteArray =
            throw IllegalArgumentException("${kind.title} 不支持${AiCapability.AUDIO_GENERATION.title}")
    fun video(call: AiCall, settings: AiProviderSettings, model: AiModel, prompt: String): ByteArray =
            throw IllegalArgumentException("${kind.title} 不支持${AiCapability.VIDEO_GENERATION.title}")
}

/** OpenAI 兼容的 AI 生成 Provider。 */
internal class OpenAiCompatibleProvider(override val kind: AiProviderKind = AiProviderKind.OPENAI_COMPATIBLE) : AiProvider {
    override val capabilities = setOf(AiCapability.CHAT, AiCapability.SUMMARY, AiCapability.IMAGE_GENERATION,
            AiCapability.AUDIO_GENERATION, AiCapability.VIDEO_GENERATION)

    override fun models(call: AiCall, settings: AiProviderSettings): List<AiModel> =
            call.models(settings.request("")).map(::AiModel)

    override fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability, task: AiTask,
                          input: String, prompt: String, instruction: String, maxOutputTokens: Int?,
                          images: List<ByteArray>, tools: Boolean, allowTruncated: Boolean): String {
        require(model.enabled) { "模型已停用" }
        return call.generate(settings.request(model.id), task, input, prompt, instruction, maxOutputTokens, images, tools, allowTruncated)
    }

    override fun speech(call: AiCall, settings: AiProviderSettings, model: AiModel, input: String): ByteArray {
        require(model.enabled) { "模型已停用" }
        return call.generateSpeech(settings.request(model.id), input)
    }

    override fun video(call: AiCall, settings: AiProviderSettings, model: AiModel, prompt: String): ByteArray {
        require(model.enabled) { "模型已停用" }
        return call.generateVideo(settings.request(model.id), prompt)
    }
}

/** 根据 Provider 类型分派 AI 请求。 */
internal class AiProviderRouter(providers: List<AiProvider> = listOf(OpenAiCompatibleProvider())) {
    private val byKind = providers.associateBy { it.kind }
    init { require(byKind.size == providers.size) { "Provider 类型重复" } }

    fun models(kind: AiProviderKind, call: AiCall, settings: AiProviderSettings): List<AiModel> =
            requireProvider(kind).models(call, settings)

    fun generate(profile: AiProviderProfile, route: AiModelRoute, capability: AiCapability, call: AiCall,
                 task: AiTask, input: String, prompt: String = "", instruction: String = task.instruction,
                 maxOutputTokens: Int? = null, images: List<ByteArray> = emptyList(), tools: Boolean = false,
                 allowTruncated: Boolean = false): String {
        val provider = providerFor(profile, route, capability)
        val model = routeModel(profile, route, capability)
        return provider.generate(call, profile.settings, model, capability, task, input, prompt, instruction,
                maxOutputTokens, images, tools, allowTruncated)
    }

    fun generateSpeech(profile: AiProviderProfile, route: AiModelRoute, call: AiCall, input: String): ByteArray {
        val provider = providerFor(profile, route, AiCapability.AUDIO_GENERATION)
        val model = routeModel(profile, route, AiCapability.AUDIO_GENERATION)
        return provider.speech(call, profile.settings, model, input)
    }

    fun generateVideo(profile: AiProviderProfile, route: AiModelRoute, call: AiCall, prompt: String): ByteArray {
        val provider = providerFor(profile, route, AiCapability.VIDEO_GENERATION)
        val model = routeModel(profile, route, AiCapability.VIDEO_GENERATION)
        return provider.video(call, profile.settings, model, prompt)
    }

    private fun providerFor(profile: AiProviderProfile, route: AiModelRoute, capability: AiCapability): AiProvider {
        require(route.providerId == profile.id) { "能力路由与 Provider 不匹配" }
        val provider = requireProvider(profile.kind)
        require(capability in provider.capabilities) { "${profile.name} 不支持${capability.title}" }
        return provider
    }

    private fun routeModel(profile: AiProviderProfile, route: AiModelRoute, capability: AiCapability): AiModel {
        // 语音生成可由服务自身决定语音模型，路由允许不指定模型编号。
        if (capability == AiCapability.AUDIO_GENERATION && route.modelId.isBlank()) return AiModel("", "服务默认语音")
        val model = profile.models.firstOrNull { it.id == route.modelId }
                ?: throw IllegalStateException("模型不存在：${route.modelId}")
        require(model.enabled) { "模型已停用" }
        return model
    }

    fun supports(kind: AiProviderKind, capability: AiCapability): Boolean =
            byKind[kind]?.capabilities?.contains(capability) == true

    private fun requireProvider(kind: AiProviderKind): AiProvider =
            byKind[kind] ?: throw IllegalStateException("尚未接入 $kind Provider")
}

internal fun AiTask.capability(): AiCapability = when (this) {
    AiTask.SUMMARY, AiTask.READ -> AiCapability.SUMMARY
    AiTask.REPLY -> AiCapability.CHAT
}
