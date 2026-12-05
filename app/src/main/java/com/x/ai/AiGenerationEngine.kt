package com.x.ai

/** AI 生成路由与宿主消息/发送实现之间的服务边界。 */
internal class AiGenerationEngine(
        private val routes: AiRouteRepository,
        private val providerRouter: AiProviderRouter = AiProviderRouter()
) {
    data class Session internal constructor(val snapshot: List<String?>, val resolved: AiResolvedRoute, val capability: AiCapability)

    fun prepare(capability: AiCapability): Session {
        var snapshot = routes.snapshot()
        repeat(3) {
            val resolved = routes.resolve(capability)
            val current = routes.snapshot()
            if (current == snapshot) return Session(current, resolved, capability)
            snapshot = current
        }
        error("AI 接口配置持续变化，无法开始本次任务")
    }

    fun generate(session: Session, call: AiCall, task: AiTask, input: String, prompt: String = "",
                 instruction: String = task.instruction, maxOutputTokens: Int? = null, verify: () -> Unit = {}): String {
        verify()
        check(session.snapshot == routes.snapshot()) { "接口配置已变化，本次任务已取消" }
        val result = providerRouter.generate(session.resolved.profile, session.resolved.route,
                session.capability, call, task, input, prompt, instruction, maxOutputTokens)
        verify()
        check(session.snapshot == routes.snapshot()) { "接口配置已变化，本次结果已取消" }
        return result
    }
}
