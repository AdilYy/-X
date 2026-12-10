package com.x.ai

import com.sun.net.httpserver.HttpServer
import com.x.api.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AiOpenToolsTest {
    private fun serve(handler: (JsonObject) -> String, block: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                val body = Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject
                val bytes = handler(body).toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        server.start()
        try { block("http://127.0.0.1:${server.address.port}/v1") } finally { server.stop(0) }
    }
    private fun registry(counter: AtomicInteger) = AiToolRegistry().apply {
        add("lookup", "lookup", AiToolRegistry.objectSchema(emptyMap())) { counter.incrementAndGet().toString() }
    }
    private fun toolReply(format: AiFormat, round: Int): String = if (format == AiFormat.CHAT)
        """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"c$round","type":"function","function":{"name":"lookup","arguments":"{}"}}]}}]}"""
    else """{"status":"completed","output":[{"type":"reasoning","id":"r$round","encrypted_content":"encrypted-$round"},{"type":"function_call","call_id":"c$round","name":"lookup","arguments":"{}"}]}"""
    private fun finalReply(format: AiFormat) = if (format == AiFormat.CHAT) """{"choices":[{"finish_reason":"stop","message":{"content":"完整答案"}}]}"""
        else """{"status":"completed","output":[{"type":"message","phase":"final_answer","content":[{"type":"output_text","text":"完整答案"}]}]}"""

    @Test fun `两种协议均可超过三轮工具且保留推理与调用输出`() {
        for (format in AiFormat.entries) {
            val count = AtomicInteger(); val executed = AtomicInteger()
            serve({ body ->
                val round = count.getAndIncrement()
                assertTrue(body["tools"]!!.jsonArray.isNotEmpty())
                if (round > 0 && format == AiFormat.RESPONSES) {
                    val items = body["input"]!!.jsonArray
                    assertTrue(items.any { (it as? JsonObject)?.get("encrypted_content") == JsonPrimitive("encrypted-0") })
                    assertTrue(items.any { (it as? JsonObject)?.get("type") == JsonPrimitive("function_call_output") })
                }
                if (round < 6) toolReply(format, round) else finalReply(format)
            }) { address ->
                val call = AiCall().apply { toolRegistry = registry(executed) }
                assertEquals("完整答案", call.generate(AiOptions(address, "key", "model", format), AiTask.REPLY, "问题", tools = true))
                assertEquals(6, executed.get()); assertEquals(7, count.get())
            }
        }
    }

    @Test fun `同一响应中的联网工具并行执行并按调用顺序回填`() {
        val count = AtomicInteger()
        val bothStarted = CountDownLatch(2)
        val tools = AiToolRegistry().apply {
            add("search_web", "search", AiToolRegistry.objectSchema(emptyMap())) {
                bothStarted.countDown()
                check(bothStarted.await(2, TimeUnit.SECONDS)) { "search tool did not run concurrently" }
                "search result"
            }
            add("read_url", "read", AiToolRegistry.objectSchema(emptyMap())) {
                bothStarted.countDown()
                check(bothStarted.await(2, TimeUnit.SECONDS)) { "read tool did not run concurrently" }
                "read result"
            }
        }
        serve({ body ->
            val round = count.getAndIncrement()
            if (round == 0) {
                val calls = body["tools"]!!.jsonArray
                assertTrue(calls.any { it.toString().contains("search_web") })
                assertTrue(calls.any { it.toString().contains("read_url") })
                """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"s","type":"function","function":{"name":"search_web","arguments":"{}"}},{"id":"r","type":"function","function":{"name":"read_url","arguments":"{}"}}]}}]}"""
            } else {
                val results = body["messages"]!!.jsonArray.mapNotNull { it as? JsonObject }
                        .filter { it["role"] == JsonPrimitive("tool") }.map { it["content"]!!.jsonPrimitive.content }
                assertEquals(listOf("search result", "read result"), results)
                finalReply(AiFormat.CHAT)
            }
        }) { address ->
            val call = AiCall().apply { toolRegistry = tools }
            assertEquals("完整答案", call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题", tools = true))
            assertEquals(2, count.get())
        }
    }

    @Test fun `两种协议传入真实图片字节并在工具后续请求中保留`() {
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        val expected = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bytes)
        for (format in AiFormat.entries) {
            val count = AtomicInteger()
            serve({ body ->
                val messages = if (format == AiFormat.CHAT) body["messages"]!!.jsonArray else body["input"]!!.jsonArray
                val user = messages.mapNotNull { it as? JsonObject }.first { it["role"] == JsonPrimitive("user") }
                val images = user["content"]!!.jsonArray.map { it.jsonObject }
                val url = if (format == AiFormat.CHAT) images.single { it["type"] == JsonPrimitive("image_url") }["image_url"]!!.jsonObject["url"]
                        else images.single { it["type"] == JsonPrimitive("input_image") }["image_url"]
                assertEquals(expected, url!!.jsonPrimitive.content)
                val round = count.getAndIncrement()
                if (round == 0) toolReply(format, round) else finalReply(format)
            }) { address ->
                val call = AiCall().apply { toolRegistry = registry(AtomicInteger()) }
                assertEquals("完整答案", call.generate(AiOptions(address, "key", "model", format), AiTask.REPLY,
                        "识别图片", images = listOf(bytes), tools = true))
                assertEquals(2, count.get())
            }
        }
    }

    @Test fun `通用API只声明动态参数且不暴露固定值密钥`() {
        val dynamic = ApiParameter(name = "body.voice", type = ApiType.INTEGER, source = ApiSource.INPUT)
        val profile = ApiProfile(id = "p", address = "https://example.test", parameters = listOf(
                ApiParameter(name = "Authorization", location = ApiLocation.HEADER, value = "private-key", secret = true), dynamic))
        val schema = AiToolRegistry.apiSchema(profile).toString()
        assertTrue(schema.contains("body.voice")); assertFalse(schema.contains("private-key")); assertFalse(schema.contains("Authorization"))
        val values = AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", 12) })
        assertEquals(mapOf(dynamic.id to "12"), values)
        assertThrows(IllegalArgumentException::class.java) { AiToolRegistry.apiInputs(profile, buildJsonObject { put("p1", "override-key") }) }
        assertThrows(IllegalStateException::class.java) { AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", "no-number") }) }
    }

    @Test fun `媒体回复按账号会话消息隔离且旧清理不能删除新结果`() {
        val root = java.nio.file.Files.createTempDirectory("ai-media").toFile()
        try {
            val cache = AiReplyMedia(); val key = AiReplyMedia.Key("owner", "friend", 1)
            fun bundle(name: String) = AiReplyMedia.Bundle(File(root, name).apply { mkdirs() }, emptyList(), null)
            val old = cache.publish(key, bundle("old"))
            val current = bundle("new"); cache.publish(key, current); old.cancel()
            assertNull(cache.take(key.copy(owner = "another")))
            assertNull(cache.take(key.copy(message = 2)))
            assertSame(current, cache.take(key)); assertTrue(current.directory.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun `流式工具参数跨分片完整拼接且提前断流拒绝发送`() {
        val stream = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"lookup","arguments":"{\"a\":"}}]}}]}

data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"1}"}}]},"finish_reason":"tool_calls"}]}

data: [DONE]

"""
        val result = AiStreamResponse.read(stream.reader().buffered(), AiFormat.CHAT) {}
        assertEquals("{\"a\":1}", result["choices"]!!.jsonArray[0].jsonObject["message"]!!.jsonObject["tool_calls"]!!.jsonArray[0].jsonObject["function"]!!.jsonObject["arguments"]!!.jsonPrimitive.content)
        assertThrows(IllegalArgumentException::class.java) { AiStreamResponse.read("data: {\"choices\":[{\"delta\":{\"content\":\"半条\"}}]}\n\n".reader().buffered(), AiFormat.CHAT) {} }
    }

    @Test fun `图片及引用消息按原始身份核对而非改写后的提示`() {
        for (type in listOf(1, 3, 49)) {
            val target = AiReplyTarget(10, 1_234_000, "member", "模型看到的文字", type, rawContent = "member:\n原始内容")
            assertTrue(target.matches(1_234_010, type, false, "member:\n原始内容", true))
            assertFalse(target.matches(1_234_010, type, true, "member:\n原始内容", true))
            assertFalse(target.matches(1_234_010, type + 1, false, "member:\n原始内容", true))
            assertFalse(target.matches(1_234_010, type, false, "编辑后的内容", true))
        }
    }

    @Test fun `联网默认提供搜索和读取且搜索结果保留来源`() {
        val schema = AiCall().let { call -> AiToolRegistry().apply { AiWebTools.register(this, call) }.schema(AiFormat.RESPONSES) }
        assertEquals(setOf("search_web", "read_url"), schema.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet())
        val result = AiWebTools.searchResults("""<rss><channel><item><title>真实标题</title><link>https://example.com/source</link><description>摘要&amp;详情</description></item></channel></rss>""")
        assertTrue(result.contains("真实标题")); assertTrue(result.contains("https://example.com/source")); assertTrue(result.contains("摘要&详情"))
        assertThrows(Exception::class.java) { AiWebTools.searchResults("""<!DOCTYPE rss [<!ENTITY x SYSTEM "file:///secret">]><rss><channel><item><title>&x;</title></item></channel></rss>""") }
    }

    @Test fun `通用API工具实际提交动态参数并在回填时隐藏密钥`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val root = java.nio.file.Files.createTempDirectory("api-tool").toFile()
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            try {
                requests.incrementAndGet()
                assertEquals("local-secret", exchange.requestHeaders.getFirst("X-Key"))
                val body = Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject
                assertEquals("用户问题", body["question"]!!.jsonPrimitive.content)
                val bytes = """{"code":0,"data":"查询结果 local-secret"}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val profile = ApiProfile(id = "lookup", name = "查询", address = "http://127.0.0.1:${server.address.port}", method = ApiMethod.JSON,
                    aiTool = true, parameters = listOf(ApiParameter(name = "X-Key", value = "local-secret", secret = true, location = ApiLocation.HEADER),
                            ApiParameter(name = "question", source = ApiSource.INPUT, location = ApiLocation.BODY)))
            val call = AiCall(); val registry = AiToolRegistry()
            AiApiTools.register(registry, listOf(profile), root, File(root, "files"), call, {}, { error("不应返回媒体") })
            val result = registry.run(AiToolRegistry.apiName(profile), "{\"p0\":\"用户问题\"}")
            assertTrue(result.contains("查询结果")); assertFalse(result.contains("local-secret")); assertEquals(1, requests.get())
            call.cancel()
            assertThrows(java.util.concurrent.CancellationException::class.java) { registry.run(AiToolRegistry.apiName(profile), "{}") }
            assertEquals(1, requests.get())
        } finally { server.stop(0); root.deleteRecursively() }
    }

    @Test fun `生图保留所有返回图片且不强塞旧模型参数`() {
        serve({ body ->
            assertFalse(body.containsKey("response_format"))
            """{"data":[{"b64_json":"AQI="},{"b64_json":"AwQ="}]}"""
        }) { address ->
            val images = AiCall().generateImages(AiOptions(address, "key", "new-image-model"), "画面")
            assertEquals(2, images.size); assertArrayEquals(byteArrayOf(1, 2), images[0]); assertArrayEquals(byteArrayOf(3, 4), images[1])
        }
    }

    @Test fun `Responses图片优先使用image_generation工具而不是图片模型端点`() {
        serve({ body ->
            assertEquals("model", "model".let { body[it]!!.jsonPrimitive.content })
            assertTrue(body["tools"]!!.jsonArray.any { it.jsonObject["type"]?.jsonPrimitive?.content == "image_generation" })
            assertEquals("image_generation", body["tool_choice"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertFalse(body["stream"]!!.jsonPrimitive.boolean)
            "{\"status\":\"completed\",\"output\":[{\"type\":\"image_generation_call\",\"status\":\"completed\",\"result\":\"AQI=\"}]}"
        }) { address ->
            val images = AiCall().generateImages(AiOptions(address, "key", "model", AiFormat.RESPONSES), "画面")
            assertEquals(1, images.size); assertArrayEquals(byteArrayOf(1, 2), images.single())
        }
    }

    @Test fun `聊天响应中的音频不再作为媒体生成结果交付`() {
        val audioReply = """{"choices":[{"finish_reason":"stop","message":{"content":"文字回复","audio":{"data":"AQI=","transcript":"语音正文"}}}]}"""
        serve({ audioReply }) { address ->
            val delivered = ArrayList<String>()
            val call = AiCall().apply { mediaOutput = { _, mime -> delivered.add(mime) } }
            assertEquals("文字回复", call.generate(AiOptions(address, model = "model"), AiTask.REPLY, "提问"))
            assertTrue(delivered.isEmpty())
        }
    }

    @Test fun `HTTP流式Responses只发送完成事件中的最终正文`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                val bytes = ("data: {\"type\":\"response.output_text.delta\",\"delta\":\"半条\"}\n\n" +
                        "data: {\"type\":\"response.completed\",\"response\":" + finalReply(AiFormat.RESPONSES) + "}\n\n").toByteArray()
                exchange.responseHeaders.add("Content-Type", "text/event-stream")
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val options = AiOptions("http://127.0.0.1:${server.address.port}/v1", "key", "model", AiFormat.RESPONSES)
            assertEquals("完整答案", AiCall().generate(options, AiTask.REPLY, "问题"))
        } finally { server.stop(0) }
    }
}
