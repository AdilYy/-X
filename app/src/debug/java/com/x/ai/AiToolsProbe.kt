package com.x.ai

/** 独立 Android 进程中的公开网页搜索探针。 */
object AiToolsProbe {
    @JvmStatic fun main(args: Array<String>) {
        val status = try {
            val call = AiCall()
            val registry = AiToolRegistry().apply { AiWebTools.register(this, call) }
            val schema = registry.schema(AiFormat.RESPONSES).toString()
            check(schema.contains("search_web") && schema.contains("read_url"))
            val result = AiWebTools.run("search_web", "{\"query\":\"OpenAI Responses API\"}", call)
            check(result.contains("https://") && result.length > 50)
            println("{\"ok\":true,\"searchChars\":${result.length},\"chatSent\":false,\"thirdPartyModelCalled\":false}")
            0
        } catch (failure: Throwable) { failure.printStackTrace(); 1 }
        System.out.flush()
        kotlin.system.exitProcess(status)
    }
}
