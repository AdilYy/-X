package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
class AiChatApiTest {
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
    fun buildsSystemPromptWithSkillRetrievalAndSixtySecondsContext() {
        val settings = AiChatSettings(sixtySeconds = true, skillRetrieval = true)
        val prompt = AiChatPrompt.system(settings, "北京天气怎么样", "资料索引", "检索内容")
        assertTrue(prompt.contains("内置 60s 查询"))
        assertTrue(prompt.contains("[远程 Skill 资料]"))
        assertTrue(prompt.contains("[远程 Skill 检索内容]"))
    }

    @Test
    fun omitsDisabledExternalContext() {
        val settings = AiChatSettings(sixtySeconds = false, skillRetrieval = false)
        val prompt = AiChatPrompt.system(settings, "北京天气怎么样", "资料索引", "检索内容")
        assertFalse(prompt.contains("内置 60s 查询"))
        assertFalse(prompt.contains("[远程 Skill 资料]"))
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
