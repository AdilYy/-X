package com.x.ai

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AiClientTest {
    private fun withServer(handler: (HttpExchange) -> Unit, check: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val worker = Executors.newCachedThreadPool { Thread(it, "AI-mock").apply { isDaemon = true } }
        server.executor = worker
        server.createContext("/") { exchange ->
            try { handler(exchange) } catch (_: java.io.IOException) { }
            finally { exchange.close() }
        }
        server.start()
        try { check("http://127.0.0.1:${server.address.port}") }
        finally { server.stop(0); worker.shutdownNow() }
    }

    private fun HttpExchange.respond(body: String, code: Int = 200) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun response(text: String): String = buildJsonObject {
        put("choices", buildJsonArray { add(buildJsonObject {
            put("message", buildJsonObject { put("content", text) })
        }) })
    }.toString()

    @Test fun `发送所选模型与文本并读取实际正文`() {
        val request = AtomicReference<JsonObject>()
        val path = AtomicReference<String>()
        val key = AtomicReference<String>()
        withServer({ exchange ->
            path.set(exchange.requestURI.path)
            key.set(exchange.requestHeaders.getFirst("Authorization"))
            request.set(Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject)
            exchange.respond(response(" 实际结果 "))
        }) { address ->
            val call = AiCall()
            val result = call.generate(AiOptions("$address/v1/", " mock-secret ", " selected-model "), AiTask.REPLY, "来信", "语气自然")
            assertEquals("实际结果", result)
            assertEquals(1, call.requestCount.get())
            assertEquals("/v1/chat/completions", path.get())
            assertEquals("Bearer mock-secret", key.get())
            assertEquals("selected-model", request.get()["model"]?.jsonPrimitive?.content)
            assertEquals(false, request.get()["stream"]?.jsonPrimitive?.boolean)
            val messages = request.get().getValue("messages").jsonArray
            assertTrue(messages[0].jsonObject.getValue("content").jsonPrimitive.content.contains("语气自然"))
            assertFalse(messages[0].jsonObject.getValue("content").jsonPrimitive.content.contains(AiText.DEFAULT_REPLY_PROMPT))
            assertEquals("来信", messages[1].jsonObject.getValue("content").jsonPrimitive.content)
        }
    }

    @Test fun `两种自动回复格式空要求使用默认填写后不叠加默认`() {
        val request = AtomicReference<JsonObject>()
        withServer({ exchange ->
            request.set(Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject)
            if (exchange.requestURI.path.endsWith("/responses")) exchange.respond("""{"output":[{"type":"message","content":[{"type":"output_text","text":"回复"}]}]}""")
            else exchange.respond(response("回复"))
        }) { address ->
            for (format in AiFormat.entries) {
                for (prompt in listOf(" \n", "用英文回复")) {
                    AiCall().generate(AiOptions(address, "key", "model", format), AiTask.REPLY, "问题", prompt)
                    val body = request.get()
                    val system = if (format == AiFormat.CHAT) body.getValue("messages").jsonArray[0].jsonObject.getValue("content").jsonPrimitive.content
                        else body.getValue("instructions").jsonPrimitive.content
                    assertEquals(prompt.isBlank(), system.contains(AiText.DEFAULT_REPLY_PROMPT))
                    if (prompt.isNotBlank()) assertTrue(system.contains(prompt))
                }
            }
        }
    }

    @Test fun `鉴权额度与服务错误不回显服务器正文`() {
        val status = AtomicInteger(401)
        withServer({ it.respond("echo mock-secret", status.get()) }) { address ->
            for (code in listOf(401, 429, 500)) {
                status.set(code)
                val error = runCatching { AiCall().generate(AiOptions(address, "mock-secret", "model"), AiTask.READ, "内容") }.exceptionOrNull()
                assertNotNull(error)
                assertTrue(error!!.message.orEmpty().contains(code.toString()))
                assertFalse(error.message.orEmpty().contains("mock-secret"))
            }
        }
    }

    @Test fun `服务错误摘要保留可诊断信息并遮蔽密钥`() {
        withServer({ it.respond("""{"error":{"message":"invalid key: mock-secret; Authorization: Bearer mock-secret"}}""", 403) }) { address ->
            val error = runCatching {
                AiCall().generate(AiOptions(address, "mock-secret", "model"), AiTask.READ, "内容")
            }.exceptionOrNull()
            val message = error?.message.orEmpty()
            assertTrue(message.contains("403"))
            assertTrue(message.contains("invalid key"))
            assertFalse(message.contains("mock-secret"))
            assertFalse(message.contains("Bearer mock-secret"))
        }
    }

    @Test fun `重定向不会自动再次发送带密钥的请求`() {
        val requests = AtomicInteger()
        withServer({ exchange ->
            requests.incrementAndGet()
            exchange.responseHeaders.add("Location", "/redirected")
            exchange.respond("redirect", 302)
        }) { address ->
            val error = runCatching { AiCall().generate(AiOptions(address, "key", "model"), AiTask.READ, "内容") }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("重定向"))
            assertEquals(1, requests.get())
        }
    }

    @Test fun `空正文和非文字正文均不能作为连接测试成功`() {
        val body = AtomicReference(response("   "))
        withServer({ it.respond(body.get()) }) { address ->
            for (value in listOf(response("   "), "{\"choices\":[{\"message\":{\"content\":42}}]}", "{\"choices\":[]}")) {
                body.set(value)
                assertTrue(runCatching { AiCall().generate(AiOptions(address, "key", "model"), AiTask.READ, "内容") }.isFailure)
            }
        }
    }

    @Test fun `格式错误使用可读提示且不回显响应正文`() {
        withServer({ it.respond("invalid mock-secret") }) { address ->
            val error = runCatching { AiCall().generate(AiOptions(address, "key", "model"), AiTask.READ, "内容") }.exceptionOrNull()
            assertEquals("接口响应格式不正确，请使用 OpenAI 兼容接口", error?.message)
        }
    }

    @Test fun `输入及服务端输出不受旧字符和响应上限限制`() {
        val output = "x".repeat(1_048_577)
        withServer({ exchange ->
            val body = Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject
            assertEquals(40_000, body.getValue("messages").jsonArray[1].jsonObject.getValue("content").jsonPrimitive.content.length)
            exchange.respond(response(output))
        }) { address -> assertEquals(output, AiCall().generate(AiOptions(address, "key", "model"), AiTask.READ, "字".repeat(40_000))) }
    }

    @Test fun `提前取消不会发送网络请求`() {
        val requests = AtomicInteger()
        withServer({ requests.incrementAndGet(); it.respond(response("结果")) }) { address ->
            val call = AiCall()
            call.cancel()
            val error = runCatching { call.generate(AiOptions(address, "key", "model"), AiTask.READ, "内容") }.exceptionOrNull()
            assertTrue(error is CancellationException)
            assertEquals(0, requests.get())
        }
    }

    @Test fun `网络等待期间取消可结束请求`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        withServer({ exchange ->
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            exchange.respond(response("迟到结果"))
        }) { address ->
            val worker = Executors.newSingleThreadExecutor()
            val call = AiCall()
            try {
                val future = worker.submit<String> { call.generate(AiOptions(address, "key", "model"), AiTask.READ, "内容") }
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                call.cancel()
                val error = runCatching { future.get(5, TimeUnit.SECONDS) }.exceptionOrNull()
                assertTrue(error?.cause is CancellationException)
            } finally { release.countDown(); call.cancel(); worker.shutdownNow() }
        }
    }

    @Test fun `流式总结请求接收累计正文并保留用量`() {
        val request = AtomicReference<JsonObject>()
        val deltas = java.util.Collections.synchronizedList(mutableListOf<String>())
        val records = mutableListOf<AiUsage>()
        withServer({ exchange ->
            request.set(Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject)
            val stream = "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"reasoning_content\":\"思考\"}}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{\"content\":\"第一\"}}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{\"content\":\"第二\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5,\"total_tokens\":15}}\n\n" +
                    "data: [DONE]\n\n"
            val bytes = stream.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
        }) { address ->
            val call = AiCall(recordUsage = { records.add(it) })
            call.streamDelta = { deltas.add(it) }
            assertEquals("第一第二", call.generate(AiOptions(address, "key", "model"), AiTask.SUMMARY, "素材"))
            assertEquals(true, request.get()["stream"]?.jsonPrimitive?.boolean)
            assertEquals(listOf("第一", "第一第二"), deltas.toList())
            assertEquals(listOf(AiUsage(10, 5, 15)), records)
        }
    }

    @Test fun `Responses使用独立请求格式并只读取最终正文`() {
        val request = AtomicReference<JsonObject>()
        withServer({ exchange ->
            assertEquals("/v1/responses", exchange.requestURI.path)
            request.set(Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject)
            exchange.respond("""{"status":"completed","output":[{"type":"reasoning","summary":[{"text":"不应出现"}]},{"type":"message","phase":"commentary","content":[{"type":"output_text","text":"中间过程"}]},{"type":"message","status":"completed","phase":"final_answer","content":[{"type":"output_text","text":"第一段"},{"type":"output_text","text":"第二段"}]}]}""")
        }) { address ->
            assertEquals("第一段\n第二段", AiCall().generate(AiOptions("$address/v1/chat/completions", "key", "model", AiFormat.RESPONSES), AiTask.READ, "待总结"))
            assertEquals("待总结", request.get()["input"]?.jsonPrimitive?.content)
            assertTrue(request.get().containsKey("instructions"))
            assertFalse(request.get().containsKey("messages"))
            assertEquals(false, request.get()["store"]?.jsonPrimitive?.boolean)
        }
    }

    @Test fun `Responses未完成或只有拒绝和推理时不作为有效正文`() {
        val body = AtomicReference("")
        withServer({ it.respond(body.get()) }) { address ->
            for (value in listOf(
                    """{"status":"incomplete","output":[{"type":"message","content":[{"type":"output_text","text":"半条回复"}]}]}""",
                    """{"status":"completed","output":[{"type":"message","content":[{"type":"refusal","refusal":"拒绝"}]}]}""",
                    """{"output":[{"type":"reasoning","summary":[{"type":"summary_text","text":"内部思考"}]}]}""")) {
                body.set(value)
                assertTrue(runCatching { AiCall().generate(AiOptions(address, "key", "model", AiFormat.RESPONSES), AiTask.REPLY, "问题") }.isFailure)
            }
        }
    }

    @Test fun `两种生成协议使用独立的输出预算字段`() {
        val request = AtomicReference<JsonObject>()
        withServer({ exchange ->
            request.set(Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject)
            if (exchange.requestURI.path.endsWith("/responses"))
                exchange.respond("""{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"结果"}]}]}""")
            else exchange.respond(response("结果"))
        }) { address ->
            for (format in AiFormat.entries) {
                AiCall().generate(AiOptions(address, "key", "model", format), AiTask.SUMMARY, "素材",
                        maxOutputTokens = 2048)
                val body = request.get()
                val expected = if (format == AiFormat.RESPONSES) "max_output_tokens" else "max_tokens"
                val unused = if (format == AiFormat.RESPONSES) "max_tokens" else "max_output_tokens"
                assertEquals(2048, body.getValue(expected).jsonPrimitive.int)
                assertFalse(body.containsKey(unused))
            }
        }
    }

    @Test fun `获取模型用GET无需先填模型并去重有效标识`() {
        withServer({ exchange ->
            assertEquals("GET", exchange.requestMethod)
            assertEquals("/v1/models", exchange.requestURI.path)
            assertEquals("Bearer key", exchange.requestHeaders.getFirst("Authorization"))
            exchange.respond("""{"data":[{"id":"model-b"},{"id":"model-a"},{"id":"model-a"},{"id":""},{"id":42}]}""")
        }) { address ->
            assertEquals(listOf("model-a", "model-b"), AiCall().models(AiOptions("$address/v1/responses", "key")))
        }
    }

    @Test fun `OpenAI兼容服务复用模型列表和生成接口`() {
        val path = AtomicReference<String>()
        val key = AtomicReference<String>()
        val body = AtomicReference<JsonObject>()
        withServer({ exchange ->
            path.set(exchange.requestURI.path)
            key.set(exchange.requestHeaders.getFirst("Authorization"))
            if (exchange.requestMethod == "GET") exchange.respond("""{"data":[{"id":"mimo-v2.6-pro"}]}""")
            else {
                body.set(Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject)
                exchange.respond(response("MiMo result"))
            }
        }) { address ->
            val kind = AiProviderKind.OPENAI_COMPATIBLE
            val settings = AiProviderSettings("$address/v1", "mimo-test-key")
            val router = AiProviderRouter()
            assertEquals(listOf("mimo-v2.6-pro"), router.models(kind, AiCall(), settings).map { it.id })
            assertEquals("/v1/models", path.get())
            assertEquals("Bearer mimo-test-key", key.get())

            val model = AiModel("mimo-v2.6-pro")
            val profile = AiProviderProfile("mimo", "兼容接口", kind, settings, listOf(model), model.id)
            assertEquals("MiMo result", router.generate(profile, AiModelRoute(profile.id, model.id), AiCapability.CHAT,
                    AiCall(), AiTask.REPLY, "question"))
            assertEquals("/v1/chat/completions", path.get())
            assertEquals("Bearer mimo-test-key", key.get())
            assertEquals("mimo-v2.6-pro", body.get().getValue("model").jsonPrimitive.content)
        }
    }

    @Test fun `列表接口拒绝空模型列表和生成接口的响应`() {
        val body = AtomicReference("{\"data\":[]}")
        withServer({ it.respond(body.get()) }) { address ->
            assertTrue(runCatching { AiCall().models(AiOptions(address, "key")) }.isFailure)
            body.set(response("生成正文"))
            assertTrue(runCatching { AiCall().models(AiOptions(address, "key")) }.isFailure)
        }
    }

    @Test fun `两种协议均由服务决定输出预算且统一发送自定义UA`() {
        withServer({ exchange ->
            assertEquals("AllowedClient/2.0", exchange.requestHeaders.getFirst("User-Agent"))
            if (exchange.requestMethod == "GET") exchange.respond("""{"data":[{"id":"model"}]}""")
            else {
                val request = Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject
                for (key in listOf("max_tokens", "max_output_tokens", "max_completion_tokens")) assertFalse(request.containsKey(key))
                if (exchange.requestURI.path.endsWith("responses")) exchange.respond("""{"output":[{"type":"message","content":[{"type":"output_text","text":"回复"}]}]}""")
                else exchange.respond(response("回复"))
            }
        }) { address ->
            for (format in AiFormat.entries) {
                val options = AiOptions(address, "key", "model", format, "AllowedClient/2.0")
                assertEquals(listOf("model"), AiCall().models(options))
                for (task in AiTask.entries) assertEquals("回复", AiCall().generate(options, task, "问题"))
            }
        }
    }

    @Test fun `未自定义UA时模型列表和所有生成使用模块专属标识`() {
        withServer({ exchange ->
            assertEquals(AiUserAgent.default, exchange.requestHeaders.getFirst("User-Agent"))
            assertTrue(AiUserAgent.default.startsWith("X/"))
            if (exchange.requestMethod == "GET") exchange.respond("""{"data":[{"id":"model"}]}""")
            else if (exchange.requestURI.path.endsWith("responses")) exchange.respond("""{"output":[{"type":"message","content":[{"type":"output_text","text":"回复"}]}]}""")
            else exchange.respond(response("回复"))
        }) { address ->
            for (format in AiFormat.entries) {
                val options = AiOptions(address, "key", "model", format, " ")
                assertEquals(listOf("model"), AiCall().models(options))
                for (task in AiTask.entries) assertEquals("回复", AiCall().generate(options, task, "问题"))
            }
        }
    }

    @Test fun `仅服务明确长度错误可缩段鉴权额度错误不归类`() {
        val status = AtomicInteger(400)
        val body = AtomicReference("""{"error":{"code":"context_length_exceeded","message":"secret"}}""")
        withServer({ it.respond(body.get(), status.get()) }) { address ->
            val options = AiOptions(address, "key", "model")
            assertTrue(runCatching { AiCall().generate(options, AiTask.READ, "内容") }.exceptionOrNull() is AiContextLimitException)
            for (code in listOf(401, 403, 429, 500)) {
                status.set(code)
                assertFalse(runCatching { AiCall().generate(options, AiTask.READ, "内容") }.exceptionOrNull() is AiContextLimitException)
            }
            status.set(400); body.set("""{"error":{"message":"invalid model"}}""")
            assertFalse(runCatching { AiCall().generate(options, AiTask.READ, "内容") }.exceptionOrNull() is AiContextLimitException)
            status.set(413)
            assertTrue(runCatching { AiCall().generate(options, AiTask.READ, "内容") }.exceptionOrNull() is AiContextLimitException)
        }
    }

    @Test fun `自定义UA拒绝换行和控制符但允许常见客户端标识`() {
        AiOptions("https://example.com", "key", "model", userAgent = "Mozilla/5.0 (Linux; Android 15) Client/1.0").validate()
        for (ua in listOf("X\r\nAuthorization: key", "X\u0000", "中文")) {
            assertTrue(runCatching { AiOptions("https://example.com", "key", "model", userAgent = ua).validate() }.isFailure)
        }
    }

    @Test fun `被截断的ChatCompletions正文不能自动发送`() {
        withServer({ it.respond("""{"choices":[{"finish_reason":"length","message":{"content":"半条内容"}}]}""") }) { address ->
            assertTrue(runCatching { AiCall().generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题") }.isFailure)
        }
    }

    @Test fun `聊天总结允许保留达到输出上限时已生成的正文`() {
        withServer({ it.respond("""{"choices":[{"finish_reason":"length","message":{"content":"半条事实清单"}}]}""") }) { address ->
            val call = AiCall()
            assertEquals("半条事实清单", call.generate(AiOptions(address, "key", "model"), AiTask.SUMMARY,
                    "素材", allowTruncated = true))
            assertTrue(runCatching { call.generate(AiOptions(address, "key", "model"), AiTask.SUMMARY, "素材") }.isFailure)
        }
        withServer({ it.respond("""{"status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"output":[{"type":"message","content":[{"type":"output_text","text":"半条总结"}]}]}""") }) { address ->
            val call = AiCall()
            assertEquals("半条总结", call.generate(AiOptions(address, "key", "model", AiFormat.RESPONSES), AiTask.SUMMARY,
                    "素材", allowTruncated = true))
            assertTrue(runCatching { call.generate(AiOptions(address, "key", "model", AiFormat.RESPONSES), AiTask.SUMMARY, "素材") }.isFailure)
        }
    }

    @Test fun `每次生成实际用量记录一次模型列表不计入Token`() {
        val records = mutableListOf<AiUsage>()
        withServer({ exchange ->
            if (exchange.requestMethod == "GET") exchange.respond("""{"data":[{"id":"model"}]}""")
            else exchange.respond("""{"choices":[{"message":{"content":"结果"}}],"usage":{"prompt_tokens":40,"completion_tokens":20,"total_tokens":60}}""")
        }) { address ->
            val call = AiCall { records.add(it) }
            val options = AiOptions(address, "key", "model")
            call.models(options)
            assertTrue(records.isEmpty())
            assertEquals(0, call.requestCount.get())
            repeat(2) { call.generate(options, AiTask.READ, "内容") }
            assertEquals(listOf(AiUsage(40, 20, 60), AiUsage(40, 20, 60)), records)
            assertEquals(2, call.requestCount.get())
        }
    }

    @Test fun `生成请求按任务分类统计模型列表不计数`() {
        val requests = mutableListOf<Boolean>()
        withServer({ exchange ->
            if (exchange.requestMethod == "GET") exchange.respond("""{"data":[{"id":"model"}]}""")
            else exchange.respond(response("ok"))
        }) { address ->
            val call = AiCall(recordRequest = requests::add)
            val options = AiOptions(address, "key", "model")
            call.models(options)
            call.generate(options, AiTask.READ, "素材")
            call.generate(options, AiTask.REPLY, "问题")
            assertEquals(listOf(false, true), requests)
            assertEquals(2, call.requestCount.get())
        }
    }

    @Test fun `生成请求各阶段只汇报状态而不包含输入正文`() {
        val stages = mutableListOf<String>()
        val input = "敏感聊天正文"
        withServer({ it.respond(response("结果")) }) { address ->
            val call = AiCall().apply { requestStage = stages::add }
            assertEquals("结果", call.generate(AiOptions(address, "key", "model"), AiTask.SUMMARY, input))
            assertTrue(stages.any { it.contains("已发送请求") })
            assertTrue(stages.any { it.contains("等待模型首字节") })
            assertTrue(stages.any { it.contains("正在接收模型正文") })
            assertTrue(stages.any { it.contains("模型响应已接收") })
            assertTrue(stages.none { it.contains(input) })
        }
    }

    @Test fun `记录Responses真实用量即使生成未完成也保留已消耗Token`() {
        val records = mutableListOf<AiUsage>()
        withServer({ it.respond("""{"status":"incomplete","usage":{"input_tokens":50,"output_tokens":10,"total_tokens":60}}""") }) { address ->
            assertTrue(runCatching { AiCall { records.add(it) }.generate(AiOptions(address, "key", "model", AiFormat.RESPONSES), AiTask.READ, "内容") }.isFailure)
            assertEquals(listOf(AiUsage(50, 10, 60)), records)
        }
    }

    @Test fun `统计存储异常不丢弃正常AI正文且HTTP失败不伪造Token`() {
        val records = mutableListOf<AiUsage>()
        withServer({ it.respond(response("结果")) }) { address ->
            assertEquals("结果", AiCall { error("统计存储不可用") }.generate(AiOptions(address, "key", "model"), AiTask.READ, "内容"))
        }
        withServer({ it.respond("{}", 403) }) { address ->
            assertTrue(runCatching { AiCall { records.add(it) }.generate(AiOptions(address, "key", "model"), AiTask.READ, "内容") }.isFailure)
            assertTrue(records.isEmpty())
        }
    }

    @Test fun `正文伪调用转为工具回填而不是原样发送`() {
        val round = AtomicInteger()
        val bodies = java.util.Collections.synchronizedList(mutableListOf<String>())
        withServer({ exchange ->
            bodies += exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            if (round.incrementAndGet() == 1) exchange.respond(response(
                    """
                    <｜DSML｜ calls>
                    <｜DSML｜ invoke name="read_url">
                    <｜DSML｜ parameter name="url" string="true">http://127.0.0.1/x</｜DSML｜ parameter>
                    </｜DSML｜ invoke>
                    </｜DSML｜ calls>
                    """.trimIndent()))
            else exchange.respond(response("没有查到可用的数据。"))
        }) { address ->
            val text = AiCall().generate(AiOptions(address, "key", "model"), AiTask.REPLY, "查一下公告", tools = true)
            assertEquals("没有查到可用的数据。", text)
        }
        assertEquals(2, bodies.size)
        assertTrue(bodies[1].contains("\"tool_calls\""))
        assertTrue(bodies[1].contains("\"role\":\"tool\""))
        assertTrue(bodies[1].contains("只能读取公网网页"))
        assertFalse(bodies[1].contains("DSML"))
    }
}
