package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
