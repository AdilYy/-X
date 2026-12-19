package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class AiChatApiTest {
    private fun jsonOf(api: AiChatExternalApi) = JSONObject()
            .put("name", api.name).put("enabled", api.enabled).put("keywords", api.keywords)
            .put("url", api.url).put("field", api.field).put("limit", api.limit)

    @Test
    fun resolvesChatCompletionsAndResponsesEndpoints() {
        assertEquals("https://api.example/v1/chat/completions",
                AiChatApi.endpoint("https://api.example/v1", "chat_completions"))
        assertEquals("https://api.example/v1/responses",
                AiChatApi.endpoint("https://api.example/v1/chat/completions", "responses"))
        assertEquals("https://api.example/proxy/v1/responses",
                AiChatApi.endpoint("https://api.example/proxy", "responses"))
        assertEquals(
                "https://api.example/v1/models",
                AiChatApi.modelsEndpoint("https://api.example/v1/responses")
        )
    }

    @Test
    fun buildsSystemPromptWithExternalApisAndSkillRetrieval() {
        val settings = AiChatSettings(externalApis = listOf(AiChatExternalApi("demo", true, "天气", "https://example.com")),
                skillRetrieval = true)
        val prompt = AiChatPrompt.system(settings, "北京天气怎么样", "资料索引", "检索内容")
        assertTrue(prompt.contains("已配置外部接口"))
        assertTrue(prompt.contains("[远程 Skill 资料]"))
        assertTrue(prompt.contains("[远程 Skill 检索内容]"))
    }

    @Test
    fun omitsDisabledExternalContext() {
        val settings = AiChatSettings(skillRetrieval = false)
        val prompt = AiChatPrompt.system(settings, "北京天气怎么样", "资料索引", "检索内容")
        assertFalse(prompt.contains("已配置外部接口"))
        assertFalse(prompt.contains("[远程 Skill 资料]"))
    }

    @Test
    fun parsesAndSerializesExternalApis() {
        val api = AiChatExternalApi("weather", true, "天气 北京", "https://api.example/weather?q={{query}}",
                "data.city", 10)
        val parsed = AiChatExternalApiSupport.parse(JSONArray().put(jsonOf(api))).single()
        assertEquals(api, parsed)
        assertTrue(AiChatExternalApiSupport.matches(parsed, "北京天气怎么样"))
    }

    @Test
    fun extractsNestedJsonAndFallsBackToText() {
        val nested = AiChatExternalApi("news", true, "新闻", "https://api.example/60s", "data.news", 2)
        assertEquals("新闻1\n新闻2", AiChatExternalApiSupport.extract(
                """{"code":200,"data":{"news":["新闻1","新闻2","新闻3"]}}""", nested))
        val rows = AiChatExternalApi("list", true, "列表", "https://api.example/list", "data.items", 3)
        assertEquals("苹果\n香蕉", AiChatExternalApiSupport.extract(
                """{"data":{"items":[{"title":"苹果"},{"name":"香蕉"}]}}""", rows))
        val text = AiChatExternalApi("plain", true, "文本", "https://api.example/plain")
        assertEquals("原始文本", AiChatExternalApiSupport.extract("原始文本", text))
    }

    @Test
    fun parsesAndSortsModelIds() {
        assertEquals(listOf("gpt-a", "gpt-b"), AiChatApi.parseModels(
                """{"data":[{"id":"gpt-b"},{"id":"gpt-a"},{"id":"gpt-b"},{"name":"ignored"}]}"""
        ))
    }

    @Test
    fun onlyMatchesSelfInGroupMentionList() {
        val message = "sender:\n<atuserlist><![CDATA[wxid_other,wxid_me]]></atuserlist>@Me\u2005hello"
        assertTrue(AiChatMention.mentionsSelf(message, "wxid_me"))
        assertFalse(AiChatMention.mentionsSelf(message, "wxid_not_me"))
        assertFalse(AiChatMention.mentionsSelf("sender:\n@wxid_me hello", "wxid_me"))
        assertEquals("sender:\n@Me\u2005hello", AiChatMention.clean(message))
    }

    @Test
    fun onlyAddsRelevantSkillSectionsToPrompt() {
        val skill = AiChatSkill("demo", """
                # 角色
                你是一个通用助手。

                ## 失眠
                失眠时区分心烦和虚劳，先询问持续时间。

                ## 感冒
                感冒时区分怕冷和发热，并追问是否出汗。
                """.trimIndent())
        val insomnia = AiChatPrompt.selectSkillExcerpts(skill, "最近失眠心烦怎么办")
        assertTrue(insomnia.contains("失眠时区分"))
        assertFalse(insomnia.contains("感冒时区分"))
        assertEquals("", AiChatPrompt.selectSkillExcerpts(skill, "帮我看看电影票"))
    }

    @Test
    fun normalizesSixtySecondsBaseAndBuildsPresetApis() {
        assertEquals("https://60s.okbaike.com/v2", AiChatSixtySeconds.normalizeBase("https://60s.okbaike.com"))
        assertEquals("https://60s.okbaike.com/v2", AiChatSixtySeconds.normalizeBase("60s.okbaike.com/"))
        assertEquals("https://60s.okbaike.com/v2", AiChatSixtySeconds.normalizeBase("https://60s.okbaike.com/v2/"))
        assertEquals("https://example.com/proxy/v2", AiChatSixtySeconds.normalizeBase("https://example.com/proxy/v2"))
        assertEquals("http://127.0.0.1:8080/v2", AiChatSixtySeconds.normalizeBase("http://127.0.0.1:8080"))
        assertEquals(
                "https://60s.okbaike.com/v2/weather?query={{query}}&encoding=text",
                AiChatSixtySeconds.presets.first { it.id == "weather" }.toApi("60s.okbaike.com").url
        )
        assertEquals(
                "https://mirror.example/v2/60s?encoding=image-proxy",
                AiChatSixtySeconds.presets.first { it.id == "60s-image" }.toApi("https://mirror.example").url
        )
        assertEquals("data.audio.url", AiChatSixtySeconds.presets.first { it.id == "changya" }.field)
        assertEquals(AiChatSixtySeconds.presets.size, AiChatSixtySeconds.presets.map { it.id }.toSet().size)
        assertEquals(AiChatSixtySeconds.presets.size, AiChatSixtySeconds.presets.map { it.title }.toSet().size)
    }

    @Test
    fun stripsKeywordsAndColloquialWordsFromQuery() {
        val weather = AiChatSixtySeconds.presets.first { it.id == "weather" }.toApi("https://60s.okbaike.com/v2")
        assertEquals("北京", AiChatExternalApiSupport.queryText(weather, "北京天气怎么样"))
        assertEquals("北京", AiChatExternalApiSupport.queryText(weather, "帮我查一下今天北京天气"))
        assertEquals("", AiChatExternalApiSupport.queryText(weather, "天气怎么样"))
        assertEquals(
                "https://60s.okbaike.com/v2/weather?query=%E5%8C%97%E4%BA%AC&encoding=text",
                AiChatExternalApiSupport.templateFor(weather, "北京天气怎么样")
        )
        val baike = AiChatSixtySeconds.presets.first { it.id == "baike" }.toApi("https://60s.okbaike.com/v2")
        assertEquals("故宫", AiChatExternalApiSupport.queryText(baike, "百科 故宫"))
        assertEquals("故宫", AiChatExternalApiSupport.queryText(baike, "故宫百科"))
        val lyric = AiChatSixtySeconds.presets.first { it.id == "lyric" }.toApi("https://60s.okbaike.com/v2")
        assertEquals("晴天", AiChatExternalApiSupport.queryText(lyric, "歌词 晴天"))
        val qrcode = AiChatSixtySeconds.presets.first { it.id == "qrcode" }.toApi("https://60s.okbaike.com/v2")
        assertEquals("https://example.com", AiChatExternalApiSupport.queryText(qrcode, "生成二维码 https://example.com"))
        val fake = AiChatExternalApi("原文", true, "原文", "https://example.com/api?q={{query}}")
        assertEquals("https://example.com/api?q=hello%20world",
                AiChatExternalApiSupport.templateFor(fake, "原文 hello world"))
    }

    @Test
    fun prefersMoreSpecificPresetKeywords() {
        val weather = AiChatSixtySeconds.presets.first { it.id == "weather" }.toApi(AiChatSixtySeconds.DEFAULT_BASE)
        val forecast = AiChatSixtySeconds.presets.first { it.id == "weather-forecast" }.toApi(AiChatSixtySeconds.DEFAULT_BASE)
        val duanzi = AiChatSixtySeconds.presets.first { it.id == "duanzi" }.toApi(AiChatSixtySeconds.DEFAULT_BASE)
        val dadJoke = AiChatSixtySeconds.presets.first { it.id == "dad-joke" }.toApi(AiChatSixtySeconds.DEFAULT_BASE)
        val apis = listOf(weather, forecast, duanzi, dadJoke)
        assertEquals(weather, AiChatExternalApiSupport.bestMatch(apis, "北京天气怎么样"))
        assertEquals(forecast, AiChatExternalApiSupport.bestMatch(apis, "北京天气预报"))
        assertEquals(dadJoke, AiChatExternalApiSupport.bestMatch(apis, "讲个冷笑话"))
        assertEquals(duanzi, AiChatExternalApiSupport.bestMatch(apis, "讲个段子"))
        assertEquals(
                AiChatSixtySeconds.presets.first { it.id == "60s-text" }.toApi(AiChatSixtySeconds.DEFAULT_BASE),
                AiChatExternalApiSupport.bestMatch(
                        listOf(
                                AiChatSixtySeconds.presets.first { it.id == "60s-image" }.toApi(AiChatSixtySeconds.DEFAULT_BASE),
                                AiChatSixtySeconds.presets.first { it.id == "60s-text" }.toApi(AiChatSixtySeconds.DEFAULT_BASE)
                        ), "60秒文字"
                )
        )
    }

    @Test
    fun reportsSixtySecondsBusinessErrors() {
        val api = AiChatExternalApi("天气", true, "天气", "https://60s.okbaike.com/v2/weather?query={{query}}&encoding=text")
        val failure = runCatching {
            AiChatExternalApiSupport.extract(
                    """{"code":404,"message":"获取成功。","data":{"error":"未找到城市: 北京天气怎么样"}}""", api)
        }
        assertTrue(failure.isFailure)
        assertTrue(failure.exceptionOrNull()?.message.orEmpty().contains("未找到城市"))
        val directoryListing = runCatching {
            AiChatExternalApiSupport.extract("""{"api_name":"60s-api","endpoints":[]}""", api)
        }
        assertTrue(directoryListing.isFailure)
        assertTrue(directoryListing.exceptionOrNull()?.message.orEmpty().contains("60s API"))
    }

    @Test
    fun sniffsMediaAndExtractsMediaReferences() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val wav = "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.ISO_8859_1)
        val mp3 = "ID3\u0004\u0000".toByteArray(Charsets.ISO_8859_1)
        val mp4 = "\u0000\u0000\u0000\u0018ftypmp42".toByteArray(Charsets.ISO_8859_1)
        assertEquals(AiChatMediaKind.IMAGE, AiChatMediaSniff.kind("image/png", png, "https://x/60s"))
        assertEquals(AiChatMediaKind.IMAGE, AiChatMediaSniff.kind("application/octet-stream", png, "https://x/file"))
        assertEquals("png", AiChatMediaSniff.extension(AiChatMediaKind.IMAGE, "application/octet-stream", png, ""))
        assertEquals(AiChatMediaKind.AUDIO, AiChatMediaSniff.kind("audio/x-wav", wav, "https://x/a.wav"))
        assertEquals("wav", AiChatMediaSniff.extension(AiChatMediaKind.AUDIO, "audio/x-wav", wav, "https://x/a"))
        assertEquals(AiChatMediaKind.AUDIO, AiChatMediaSniff.kind("", mp3, "https://x/a"))
        assertEquals(AiChatMediaKind.VIDEO, AiChatMediaSniff.kind("application/octet-stream", mp4, "https://x/v"))
        assertNull(AiChatMediaSniff.kind("text/plain; charset=utf-8", "{\"code\":200}".toByteArray(), "https://x/weather"))
        assertNull(AiChatMediaSniff.kind("text/html", "<html>error</html>".toByteArray(), "https://x/error"))
        assertEquals("https://cdn.example/a.wav?auth=1",
                AiChatExternalApiSupport.mediaReference("https://cdn.example/a.wav?auth=1"))
        assertNull(AiChatExternalApiSupport.mediaReference("https://example.com/article/123"))
        val dataUrl = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png)
        assertEquals(dataUrl, AiChatExternalApiSupport.mediaReference(dataUrl))
        val decoded = AiChatExternalApiSupport.decodeDataUrl(dataUrl)
        assertEquals(AiChatMediaKind.IMAGE, decoded.kind)
        assertEquals(png.size, decoded.bytes.size)
    }

    @Test
    fun requestsTextMediaAndBusinessErrorsOverHttp() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val wav = "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray(Charsets.ISO_8859_1)
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val base = "http://127.0.0.1:$port"
        fun reply(path: String, type: String, body: ByteArray) {
            server.createContext(path) { exchange ->
                exchange.responseHeaders.add("Content-Type", type)
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        reply("/img", "image/png", png)
        reply("/audio.wav", "audio/x-wav", wav)
        reply("/text", "text/plain; charset=utf-8", "北京 晴 1°C".toByteArray())
        reply("/json", "application/json; charset=utf-8",
                """{"code":200,"data":{"audio":{"url":"$base/audio.wav"}}}""".toByteArray())
        reply("/error", "application/json; charset=utf-8",
                """{"code":404,"message":"获取成功。","data":{"error":"未找到城市: 北京天气怎么样"}}""".toByteArray())
        server.start()
        val directory = java.nio.file.Files.createTempDirectory("x-ai-api").toFile()
        try {
            val imageApi = AiChatExternalApi("图片", true, "图片", "$base/img")
            val image = AiChatExternalApiSupport.request(imageApi, "图片", directory)
            assertTrue(image is AiChatExternalResult.Media)
            image as AiChatExternalResult.Media
            assertEquals(AiChatMediaKind.IMAGE, image.kind)
            assertEquals("png", image.file.extension)
            assertEquals(png.size.toLong(), image.file.length())

            val audioApi = AiChatExternalApi("唱歌", true, "唱歌", "$base/json", "data.audio.url")
            val audio = AiChatExternalApiSupport.request(audioApi, "唱歌", directory)
            assertTrue(audio is AiChatExternalResult.Media)
            audio as AiChatExternalResult.Media
            assertEquals(AiChatMediaKind.AUDIO, audio.kind)
            assertEquals("wav", audio.file.extension)

            val textApi = AiChatExternalApi("天气", true, "天气", "$base/text?q={{query}}")
            assertEquals("北京 晴 1°C",
                    (AiChatExternalApiSupport.request(textApi, "北京天气怎么样", directory) as AiChatExternalResult.Text).value)

            val errorApi = AiChatExternalApi("错误", true, "错误", "$base/error")
            val failure = runCatching { AiChatExternalApiSupport.request(errorApi, "错误", directory) }
            assertTrue(failure.isFailure)
            assertTrue(failure.exceptionOrNull()?.message.orEmpty().contains("未找到城市"))
        } finally {
            server.stop(0)
            directory.deleteRecursively()
        }
    }
}
