package com.x.ai

/** AI 协议适配器。 */
internal interface AiProvider {
    val kind: AiProviderKind
    val capabilities: Set<AiCapability>
    fun models(call: AiCall, settings: AiProviderSettings): List<AiModel>
    fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability, task: AiTask,
                 input: String, prompt: String = "", instruction: String = task.instruction, maxOutputTokens: Int? = null): String
}

/** OpenAI 兼容的文本生成 Provider。 */
internal class OpenAiCompatibleProvider(override val kind: AiProviderKind = AiProviderKind.OPENAI_COMPATIBLE) : AiProvider {
    override val capabilities = setOf(AiCapability.CHAT, AiCapability.SUMMARY)

    override fun models(call: AiCall, settings: AiProviderSettings): List<AiModel> =
            call.models(settings.request("")).map(::AiModel)

    override fun generate(call: AiCall, settings: AiProviderSettings, model: AiModel, capability: AiCapability, task: AiTask,
                          input: String, prompt: String, instruction: String, maxOutputTokens: Int?): String {
        require(model.enabled) { "模型已停用" }
        require(capability in model.declaredCapabilities) { "该模型未声明支持${capability.title}" }
        return call.generate(settings.request(model.id), task, input, prompt, instruction, maxOutputTokens)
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
                 maxOutputTokens: Int? = null): String {
        require(route.providerId == profile.id) { "能力路由与 Provider 不匹配" }
        val provider = requireProvider(profile.kind)
        require(capability in provider.capabilities) { "${profile.name} 不支持${capability.title}" }
        val model = profile.models.firstOrNull { it.id == route.modelId }
                ?: throw IllegalStateException("模型不存在：${route.modelId}")
        require(model.enabled) { "模型已停用" }
        require(model.status(capability) != AiCapabilityStatus.UNSUPPORTED) { "${model.displayName} 不支持${capability.title}" }
        return provider.generate(call, profile.settings, model, capability, task, input, prompt, instruction, maxOutputTokens)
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
