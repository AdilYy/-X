package com.x.ai

import com.sun.net.httpserver.HttpServer
import com.x.api.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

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

    @Test fun `两种协议参数修正后仍可使用单次工具和最后一个配额`() {
        for (format in AiFormat.entries) {
            val count = AtomicInteger()
            val executed = AtomicInteger()
            val advertised = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
            serve({ body ->
                advertised.add("tools" in body)
                when (val round = count.getAndIncrement()) {
                    0 -> toolReply(format, round)
                    1 -> toolReply(format, round).replace("{}", JsonPrimitive("""{"ok":true}""").toString().removeSurrounding("\""))
                    else -> finalReply(format)
                }
            }) { address ->
                val call = AiCall().apply {
                    limits = ToolLimits(rounds = 3, calls = 1)
                    toolRegistry = AiToolRegistry().apply {
                        add("lookup", "lookup", AiToolRegistry.objectSchema(emptyMap()), once = true,
                                validate = { require(it["ok"] == JsonPrimitive(true)) }) {
                            executed.incrementAndGet().toString()
                        }
                    }
                }
                assertEquals("完整答案", call.generate(AiOptions(address, "key", "model", format), AiTask.REPLY, "问题", tools = true))
                assertEquals(listOf(true, true, false), advertised)
                assertEquals(1, executed.get())
            }
        }
    }

    @Test fun `仅短暂故障允许文本重试`() {
        assertTrue(retryableTextRequest(java.net.SocketTimeoutException()))
        assertTrue(retryableTextRequest(IllegalStateException("模型请求失败（HTTP 503）")))
        assertTrue(retryableTextRequest(IllegalStateException("接口请求过于频繁或额度不足（HTTP 429）")))
        assertFalse(retryableTextRequest(IllegalStateException("模型请求失败（HTTP 400）：HTTP 500")))
    }

    @Test fun `工具调用超过轮数上限时停止继续请求`() {
        val count = AtomicInteger()
        serve({ body ->
            count.incrementAndGet()
            toolReply(AiFormat.CHAT, 0)
        }) { address ->
            val call = AiCall().apply { toolRegistry = registry(AtomicInteger()) }
            val error = runCatching {
                call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题", tools = true)
            }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("上限"))
            assertEquals(AiCall.MAX_TOOL_ROUNDS, count.get())
        }
    }

    @Test fun `同一响应中的联网工具并行执行并按调用顺序回填`() {
        val count = AtomicInteger()
        val bothStarted = CountDownLatch(2)
        val tools = AiToolRegistry().apply {
            add("search_web", "search", AiToolRegistry.objectSchema(emptyMap()), parallel = true) {
                bothStarted.countDown()
                check(bothStarted.await(2, TimeUnit.SECONDS)) { "search tool did not run concurrently" }
                "search result"
            }
            add("read_url", "read", AiToolRegistry.objectSchema(emptyMap()), parallel = true) {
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

    @Test fun `同一轮重复工具调用只执行一次并回填同一结果`() {
        val executed = AtomicInteger()
        val tools = AiToolRegistry().apply {
            add("lookup", "lookup", AiToolRegistry.objectSchema(emptyMap())) { executed.incrementAndGet().toString() }
        }
        val count = AtomicInteger()
        serve({ body ->
            val round = count.getAndIncrement()
            if (round == 0) {
                """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"a","type":"function","function":{"name":"lookup","arguments":"{\"a\":1,\"b\":2}"}},{"id":"b","type":"function","function":{"name":"lookup","arguments":"{ \"b\":2, \"a\":1 }"}}]}}]}"""
            } else {
                val results = body["messages"]!!.jsonArray.mapNotNull { it as? JsonObject }
                        .filter { it["role"] == JsonPrimitive("tool") }.map { it["content"]!!.jsonPrimitive.content }
                assertEquals(listOf("1", "1"), results)
                finalReply(AiFormat.CHAT)
            }
        }) { address ->
            val call = AiCall().apply { toolRegistry = tools }
            assertEquals("完整答案", call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题", tools = true))
        }
        assertEquals(1, executed.get())
        assertEquals(2, count.get())
    }

    @Test fun `只读GET接口工具并行调用而写接口不参与并行`() {
        val arrived = CountDownLatch(2)
        val concurrent = java.util.concurrent.atomic.AtomicBoolean(true)
        val api = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val apiWorkers = java.util.concurrent.Executors.newCachedThreadPool { Thread(it, "api-test").apply { isDaemon = true } }
        api.executor = apiWorkers
        api.createContext("/") { exchange ->
            try {
                assertEquals("GET", exchange.requestMethod)
                arrived.countDown()
                if (!arrived.await(2, TimeUnit.SECONDS)) concurrent.set(false)
                val body = when (exchange.requestURI.path) { "/a" -> "A-OK"; else -> "B-OK" }
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "text/plain")
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        api.start()
        val root = java.nio.file.Files.createTempDirectory("api-tool-parallel").toFile()
        try {
            val base = "http://127.0.0.1:${api.address.port}"
            val profileA = ApiProfile(id = "get-a", name = "接口A", address = "$base/a", method = ApiMethod.GET, aiTool = true)
            val profileB = ApiProfile(id = "get-b", name = "接口B", address = "$base/b", method = ApiMethod.GET, aiTool = true)
            val call = AiCall()
            val registry = AiToolRegistry()
            AiApiTools.register(registry, listOf(profileA, profileB), root, File(root, "files"), call, {}) {}
            assertTrue(registry.isParallel(AiToolRegistry.apiName(profileA)))
            val post = profileA.copy(id = "post", name = "写接口", method = ApiMethod.JSON)
            val postRegistry = AiToolRegistry()
            AiApiTools.register(postRegistry, listOf(post), root, File(root, "files"), call, {}) {}
            assertFalse(postRegistry.isParallel(AiToolRegistry.apiName(post)))
            call.toolRegistry = registry
            val count = AtomicInteger()
            serve({ body ->
                val round = count.getAndIncrement()
                if (round == 0) {
                    val nameA = AiToolRegistry.apiName(profileA); val nameB = AiToolRegistry.apiName(profileB)
                    """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"a","type":"function","function":{"name":"$nameA","arguments":"{}"}},{"id":"b","type":"function","function":{"name":"$nameB","arguments":"{}"}}]}}]}"""
                } else {
                    val results = body["messages"]!!.jsonArray.mapNotNull { it as? JsonObject }
                            .filter { it["role"] == JsonPrimitive("tool") }.map { it["content"]!!.jsonPrimitive.content }
                    assertTrue(results[0].contains("A-OK")); assertTrue(results[1].contains("B-OK"))
                    finalReply(AiFormat.CHAT)
                }
            }) { address ->
                assertEquals("完整答案", call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题", tools = true))
            }
            assertTrue("只读 GET 接口未并行", concurrent.get())
            assertEquals(2, count.get())
        } finally { api.stop(0); apiWorkers.shutdownNow(); root.deleteRecursively() }
    }

    @Test fun `流式Responses正文增量按累计文本回调`() {
        val deltas = ArrayList<String>()
        val stream = """data: {"type":"response.output_text.delta","delta":"你"}

data: {"type":"response.output_text.delta","delta":"好"}

data: {"type":"response.completed","response":{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"你好"}]}]}}

"""
        val result = AiStreamResponse.read(stream.reader().buffered(), AiFormat.RESPONSES, deltas::add) {}
        assertEquals(listOf("你", "你好"), deltas)
        assertEquals("你好", result["output"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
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

    @Test fun `工具枚举按类型匹配并保留接口选项原值`() {
        val option = ApiParameter(name = "size", source = ApiSource.INPUT, type = ApiType.INTEGER,
                choices = listOf(ApiChoice("01", "小"), ApiChoice("2", "大")))
        val profile = ApiProfile(parameters = listOf(option))
        val schema = AiToolRegistry.apiSchema(profile)["properties"]!!.jsonObject["p0"]!!.jsonObject
        assertTrue(schema["description"]!!.jsonPrimitive.content.contains("小"))
        assertEquals("[1,2]", schema["enum"].toString())
        assertEquals(mapOf(option.id to "01"), AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", 1) }))
        assertThrows(IllegalArgumentException::class.java) {
            AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", 3) })
        }
    }

    @Test fun `通用API只声明动态参数且不暴露固定值密钥`() {
        val dynamic = ApiParameter(name = "body.voice", type = ApiType.INTEGER, source = ApiSource.INPUT)
        val profile = ApiProfile(id = "p", address = "https://example.test", parameters = listOf(
                ApiParameter(name = "Authorization", location = ApiLocation.HEADER, value = "private-key", secret = true), dynamic))
        val schema = AiToolRegistry.apiSchema(profile).toString()
        assertTrue(schema.contains("body.voice")); assertTrue(schema.contains("必填"))
        assertFalse(schema.contains("private-key")); assertFalse(schema.contains("Authorization"))
        val values = AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", 12) })
        assertEquals(mapOf(dynamic.id to "12"), values)
        assertThrows(IllegalArgumentException::class.java) { AiToolRegistry.apiInputs(profile, buildJsonObject { put("p1", "override-key") }) }
        assertThrows(IllegalArgumentException::class.java) { AiToolRegistry.apiInputs(profile, buildJsonObject {}) }
        assertThrows(IllegalArgumentException::class.java) { AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", " ") }) }
        assertThrows(IllegalStateException::class.java) { AiToolRegistry.apiInputs(profile, buildJsonObject { put("p0", "no-number") }) }

        val optional = ApiParameter(name = "lang", source = ApiSource.INPUT, value = "zh")
        val optionalProfile = profile.copy(parameters = listOf(optional))
        val optionalSchema = AiToolRegistry.apiSchema(optionalProfile)
        assertEquals(0, optionalSchema["required"]!!.jsonArray.size)
        assertTrue(optionalSchema.toString().contains("可省略"))
        assertTrue(AiToolRegistry.apiInputs(optionalProfile, buildJsonObject {}).isEmpty())
    }

    @Test fun `语音生成提交文本并接收二进制音频`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                assertEquals("/v1/audio/speech", exchange.requestURI.path)
                assertEquals("Bearer key", exchange.requestHeaders.getFirst("Authorization"))
                val body = Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject
                assertEquals("你好", body["input"]!!.jsonPrimitive.content)
                assertEquals("wav", body["response_format"]!!.jsonPrimitive.content)
                assertFalse(body.containsKey("model"))
                val bytes = byteArrayOf(82, 73, 70, 70, 1, 2, 3, 4)
                exchange.responseHeaders.add("Content-Type", "audio/wav")
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val options = AiOptions("http://127.0.0.1:${server.address.port}/v1", "key", "")
            assertArrayEquals(byteArrayOf(82, 73, 70, 70, 1, 2, 3, 4), AiCall().generateSpeech(options, " 你好 "))
        } finally { server.stop(0) }
    }

    @Test fun `语音接口JSON错误不回显密钥`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                val bytes = """{"error":{"message":"tts disabled secret-key"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val options = AiOptions("http://127.0.0.1:${server.address.port}/v1", "secret-key", "tts")
            val error = runCatching { AiCall().generateSpeech(options, "你好") }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("语音接口返回错误"))
            assertTrue(error?.message.orEmpty().contains("tts disabled"))
            assertFalse(error?.message.orEmpty().contains("secret-key"))
        } finally { server.stop(0) }
    }

    @Test fun `视频任务提交轮询完成并下载成品`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val paths = mutableListOf<String>()
        server.createContext("/") { exchange ->
            try {
                paths += "${exchange.requestMethod} ${exchange.requestURI.path}"
                assertEquals("Bearer key", exchange.requestHeaders.getFirst("Authorization"))
                val path = exchange.requestURI.path
                when {
                    exchange.requestMethod == "POST" && path == "/v1/videos/generations" -> {
                        val body = Json.parseToJsonElement(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).jsonObject
                        assertEquals("video-model", body["model"]!!.jsonPrimitive.content)
                        assertEquals("小猫奔跑", body["prompt"]!!.jsonPrimitive.content)
                        assertFalse(body["wait"]!!.jsonPrimitive.boolean)
                        val bytes = """{"id":"task-1","status":"queued"}""".toByteArray()
                        exchange.responseHeaders.add("Content-Type", "application/json")
                        exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
                    }
                    path == "/v1/videos/task-1" -> {
                        val bytes = """{"id":"task-1","status":"completed"}""".toByteArray()
                        exchange.responseHeaders.add("Content-Type", "application/json")
                        exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
                    }
                    path == "/v1/videos/task-1/content" -> {
                        val bytes = byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112)
                        exchange.responseHeaders.add("Content-Type", "video/mp4")
                        exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
                    }
                    else -> exchange.sendResponseHeaders(404, -1)
                }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val options = AiOptions("http://127.0.0.1:${server.address.port}/v1", "key", "video-model")
            assertArrayEquals(byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112), AiCall().generateVideo(options, "小猫奔跑"))
            assertEquals(listOf("POST /v1/videos/generations", "GET /v1/videos/task-1", "GET /v1/videos/task-1/content"), paths)
        } finally { server.stop(0) }
    }

    @Test fun `视频任务状态失败时报告错误`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                val bytes = """{"id":"task-2","status":"failed","error":{"message":"policy blocked"}}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val options = AiOptions("http://127.0.0.1:${server.address.port}/v1", "secret-key", "video-model")
            val error = runCatching { AiCall().generateVideo(options, "画面") }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("视频生成失败"))
            assertTrue(error?.message.orEmpty().contains("policy blocked"))
            assertFalse(error?.message.orEmpty().contains("secret-key"))
        } finally { server.stop(0) }
    }

    @Test fun `视频成品可从返回地址下载`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            try {
                val path = exchange.requestURI.path
                when {
                    path == "/v1/videos/generations" -> {
                        val host = exchange.requestHeaders.getFirst("Host")
                        val bytes = """{"id":"task-3","status":"completed","data":[{"url":"http://$host/files/v.mp4"}]}""".toByteArray()
                        exchange.responseHeaders.add("Content-Type", "application/json")
                        exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
                    }
                    path == "/v1/videos/task-3/content" -> exchange.sendResponseHeaders(404, -1)
                    path == "/files/v.mp4" -> {
                        val bytes = byteArrayOf(9, 8, 7)
                        exchange.responseHeaders.add("Content-Type", "video/mp4")
                        exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
                    }
                    else -> exchange.sendResponseHeaders(404, -1)
                }
            } finally { exchange.close() }
        }
        server.start()
        try {
            val options = AiOptions("http://127.0.0.1:${server.address.port}/v1", "key", "video-model")
            assertArrayEquals(byteArrayOf(9, 8, 7), AiCall().generateVideo(options, "画面"))
        } finally { server.stop(0) }
    }

    @Test fun `单轮工具数量超过上限时其余调用返回错误`() {
        val executed = AtomicInteger()
        val tools = AiToolRegistry().apply {
            add("lookup", "lookup", AiToolRegistry.objectSchema(mapOf("n" to AiToolRegistry.string("序号")))) {
                executed.incrementAndGet().toString()
            }
        }
        val count = AtomicInteger()
        serve({ body ->
            val round = count.getAndIncrement()
            if (round == 0) {
                val calls = (1..5).joinToString(",") { index ->
                    """{"id":"c$index","type":"function","function":{"name":"lookup","arguments":"{\"n\":\"$index\"}"}}"""
                }
                """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[$calls]}}]}"""
            } else {
                val results = body["messages"]!!.jsonArray.mapNotNull { it as? JsonObject }
                        .filter { it["role"] == JsonPrimitive("tool") }.map { it["content"]!!.jsonPrimitive.content }
                assertEquals(listOf("1", "2", "3", "4"), results.take(4))
                assertTrue(results[4].contains("单轮工具调用超过上限"))
                finalReply(AiFormat.CHAT)
            }
        }) { address ->
            val call = AiCall().apply { toolRegistry = tools }
            assertEquals("完整答案", call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题", tools = true))
        }
        assertEquals(AiCall.MAX_TOOL_CALLS_PER_ROUND, executed.get())
    }

    @Test fun `媒体工具每条回复只执行一次且媒体生成次数受限`() {
        val executed = AtomicInteger()
        val tools = AiToolRegistry().apply {
            listOf("shot", "voice", "clip").forEach { name ->
                add(name, name, AiToolRegistry.objectSchema(mapOf("n" to AiToolRegistry.string("序号"))),
                        media = true, once = true) {
                    executed.incrementAndGet()
                    "ok-${it["n"]!!.jsonPrimitive.content}"
                }
            }
        }
        val count = AtomicInteger()
        serve({ body ->
            val round = count.getAndIncrement()
            if (round == 0) {
                val calls = listOf("shot" to "1", "shot" to "2", "voice" to "1", "clip" to "1").joinToString(",") { (name, n) ->
                    """{"id":"$name$n","type":"function","function":{"name":"$name","arguments":"{\"n\":\"$n\"}"}}"""
                }
                """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[$calls]}}]}"""
            } else {
                val results = body["messages"]!!.jsonArray.mapNotNull { it as? JsonObject }
                        .filter { it["role"] == JsonPrimitive("tool") }.map { it["content"]!!.jsonPrimitive.content }
                assertEquals("ok-1", results[0])
                assertTrue(results[1].contains("只能调用一次"))
                assertEquals("ok-1", results[2])
                assertTrue(results[3].contains("媒体生成次数已达上限"))
                finalReply(AiFormat.CHAT)
            }
        }) { address ->
            val call = AiCall().apply { toolRegistry = tools }
            assertEquals("完整答案", call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "问题", tools = true))
        }
        assertEquals(AiCall.MAX_MEDIA_TOOL_CALLS, executed.get())
    }

    @Test fun `媒体生成成功后忽略模型附加正文`() {
        val delivered = java.util.concurrent.atomic.AtomicReference<String>()
        val call = AiCall()
        call.mediaOutput = { _, mime -> delivered.set(mime) }
        call.hasMedia = { delivered.get() != null }
        call.toolRegistry = AiToolRegistry().apply {
            add("voice", "生成语音", AiToolRegistry.objectSchema(mapOf("text" to AiToolRegistry.string("朗读文字"))),
                    media = true, once = true) {
                call.emitMedia(byteArrayOf(1, 2), "audio/wav")
                "语音已生成。本轮不要输出任何正文，直接结束回复。"
            }
        }
        val count = AtomicInteger()
        serve({ body ->
            if (count.getAndIncrement() == 0) {
                """{"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[{"id":"c1","type":"function","function":{"name":"voice","arguments":"{\"text\":\"你好\"}"}}]}}]}"""
            } else {
                val result = body["messages"]!!.jsonArray.mapNotNull { it as? JsonObject }
                        .filter { it["role"] == JsonPrimitive("tool") }.single()["content"]!!.jsonPrimitive.content
                assertTrue(result.contains("不要输出任何正文"))
                val extra = "这是一段很长的附加说明，模型没有按要求停止输出正文。".repeat(4)
                """{"choices":[{"finish_reason":"stop","message":{"content":"$extra"}}]}"""
            }
        }) { address ->
            assertEquals(AiCall.MEDIA_ONLY, call.generate(AiOptions(address, "key", "model"), AiTask.REPLY, "把你好转成语音", tools = true))
        }
        assertEquals("audio/wav", delivered.get())
        assertEquals(2, count.get())
    }

    @Test fun `工具参数日志不记录字段名称和内容`() {
        val secret = "sk-secret-value-123"
        val prompt = "很长的私密正文".repeat(10)
        val log = AiToolLog.arguments(buildJsonObject {
            put("api_key", secret)
            put("prompt", prompt)
            put("url", "https://example.com/private?token=abc")
        }.toString())
        assertFalse(log.contains(secret))
        assertFalse(log.contains("api_key"))
        assertFalse(log.contains("私密正文"))
        assertTrue(log.contains("(70字)"))
        assertTrue(log.contains("[接口地址]"))
        assertFalse(log.contains("example.com"))
        assertTrue(log.length <= 200)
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

    @Test fun `网页正文优先文章区且拦截登录和空页面`() {
        val page = AiWebTools.pageText("example.com", "<nav>导航</nav><article>正文</article>")
        assertTrue(page.contains("example.com") && page.contains("正文") && !page.contains("导航"))
        assertTrue(AiWebTools.pageText("example.org", "甲".repeat(12001)).contains("已截断"))
        assertThrows(IllegalArgumentException::class.java) { AiWebTools.pageText("example.org", "<title>请先登录</title>") }
        assertThrows(IllegalArgumentException::class.java) { AiWebTools.pageText("example.org", "<script>onlyCode()</script>") }
    }

    @Test fun `卡片缺少信息时仅使用匹配的歌曲资料`() {
        val meta = ApiCard("甲", "歌手", "", coverUrl = "cover")
        assertEquals("", AiApiTools.merge(ApiCard("乙", "", "url"), meta, "接口").coverUrl)
        assertEquals("", AiApiTools.merge(ApiCard("甲", "另一个人", "url"), meta, "接口").coverUrl)
        assertEquals("cover", AiApiTools.merge(ApiCard("接口", "", "url"), meta, "接口").coverUrl)
    }

    @Test fun `联网搜索结果数量与摘要长度有上限并去重`() {
        val items = (1..10).joinToString("") { index ->
            """<item><title>标题$index</title><link>https://example.com/$index</link><description>${"摘要内容".repeat(200)}</description></item>"""
        }
        val result = AiWebTools.searchResults("<rss><channel>$items</channel></rss>")
        assertTrue(result.contains("标题1")); assertFalse(result.contains("标题7")); assertFalse(result.contains("标题10"))
        assertTrue(result.split("摘要内容").size - 1 <= 6 * 100)
        val duplicate = AiWebTools.searchResults(
                """<rss><channel><item><title>一</title><link>https://example.com/a</link><description>甲</description></item><item><title>二</title><link>https://example.com/a</link><description>乙</description></item></channel></rss>""")
        assertEquals(1, Regex("https://example\\.com/a").findAll(duplicate).count())
    }

    @Test fun `网页读取解压压缩响应并限制解压后的正文大小`() {
        val text = "<html><body>" + "公众号文章正文".repeat(200) + "</body></html>"
        val compressed = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        assertEquals(text, AiWebTools.readBody(ByteArrayInputStream(compressed), "gzip", "text/html; charset=utf-8"))
        assertThrows(IllegalArgumentException::class.java) {
            AiWebTools.readBody(ByteArrayInputStream(compressed), "gzip", "text/html; charset=utf-8", maxBytes = 64)
        }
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
