package com.x.ai

/** 独立 Android 进程中的联网工具声明与网页解析探针。 */
object AiToolsProbe {
    @JvmStatic fun main(args: Array<String>) {
        val status = try {
            val call = AiCall()
            val registry = AiToolRegistry().apply { AiWebTools.register(this, call) }
            val schema = registry.schema(AiFormat.RESPONSES).toString()
            check(schema.contains("web_search") && schema.contains("read_url"))
            check(!registry.schema(AiFormat.CHAT).toString().contains("web_search"))
            val result = AiWebTools.pageText("example.org", "<article>网页正文</article>")
            check(result.contains("网页正文"))
            println("{\"ok\":true,\"pageChars\":${result.length},\"chatSent\":false,\"thirdPartyModelCalled\":false}")
            0
        } catch (failure: Throwable) { failure.printStackTrace(); 1 }
        System.out.flush()
        kotlin.system.exitProcess(status)
    }
}
