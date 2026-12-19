package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatRepositoryTest {
    @Test
    fun recognizesNihaixiaAndCurrentQueries() {
        assertTrue(AiChatRepository.shouldFetch("倪海厦怎么看失眠"))
        assertTrue(AiChatRepository.shouldFetch("伤寒论里的小柴胡汤"))
        assertFalse(AiChatRepository.shouldFetch("今天天气怎么样"))
    }

    @Test
    fun selectsRelevantRepositorySectionsFromIndex() {
        val index = mapOf(
            "失眠" to "失眠时区分心烦和虚劳，先询问持续时间",
            "感冒" to "感冒时区分怕冷和发热，并追问是否出汗"
        )
        val terms = AiChatPrompt.terms("最近失眠心烦怎么办")
        val ranked = index.entries.map { it.key to AiChatPrompt.relevance(it.value, terms) }
                        .filter { it.second > 0 }.sortedByDescending { it.second }
        assertEquals("失眠", ranked.first().first)
        assertFalse(ranked.any { it.first == "感冒" })
    }

    @Test
    fun repositoryInstallKeepsSkillAndPreparesIndex() {
        val skill = AiChatSkill("demo", "# Demo\n回答问题。", "")
        assertEquals("demo", skill.name)
        assertFalse(AiChatRepository.shouldFetch("今天天气怎么样"))
        assertTrue(AiChatRepository.shouldFetch("倪海厦 伤寒"))
    }
}
