package com.x.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 适配问题明细的持久化格式。 */
class AdaptationIssueTest {

    @Test
    fun roundTripKeepsFieldsAndFlags() {
        val issues = listOf(
                AdaptationIssue("revoke_entry", "缺失", "探针要求 1 个候选，实际 0", false),
                AdaptationIssue("sns_clean", "可选缺失", "宿主版本没有这个方法", true),
                AdaptationIssue("voice_repeat", "降级", "依赖目标未命中", false)
        )
        val decoded = AdaptationIssue.decode(AdaptationIssue.encode(issues))
        assertEquals(issues, decoded)
        assertEquals(1, decoded.count { it.expected })
    }

    @Test
    fun roundTripKeepsSeparatorsInsideFields() {
        val issue = AdaptationIssue("id\twith\ttab", "降级", "第一行\n第二行\r\\n")
        val decoded = AdaptationIssue.decode(AdaptationIssue.encode(listOf(issue)))
        assertEquals(listOf(issue), decoded)
    }

    @Test
    fun roundTripKeepsFeatureName() {
        val issue = AdaptationIssue("revoke_entry", "缺失", "探针 0 个候选", false, "防撤回")
        assertEquals(listOf(issue), AdaptationIssue.decode(AdaptationIssue.encode(listOf(issue))))
    }

    @Test
    fun decodeAcceptsRecordsWithoutName() {
        val decoded = AdaptationIssue.decode("0\trevoke_entry\t缺失\t探针 0 个候选")
        assertEquals("", decoded.single().name)
        assertEquals("revoke_entry", decoded.single().id)
    }

    @Test
    fun decodeSkipsBrokenLines() {
        val text = "1\ta\t可选缺失\tx\n坏行\n0\tb\t缺失\ty"
        val decoded = AdaptationIssue.decode(text)
        assertEquals(listOf("a", "b"), decoded.map { it.id })
        assertTrue(decoded.first().expected)
    }

    @Test
    fun emptyTextDecodesToEmpty() {
        assertTrue(AdaptationIssue.decode("").isEmpty())
        assertTrue(AdaptationIssue.encode(emptyList()).isEmpty())
    }
}
