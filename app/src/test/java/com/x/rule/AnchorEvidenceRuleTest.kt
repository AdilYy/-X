package com.x.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 多证据组与字段访问条件的规则解析。 */
class AnchorEvidenceRuleTest {

    private fun parse(rule: String): AnchorRule =
            RuleSetParser.parse("""{"schemaVersion":1,"hostId":"wechat","rulesVersion":1,"rules":[$rule]}""",
                    "test").rules.single()

    @Test
    fun evidenceGroupsAndFieldConditionsAreParsed() {
        val rule = parse("""
            {"id":"message_insert","name":"消息入库","returnType":"long","paramCount":1,
             "classStrings":["MsgInfoStorage"],
             "usingFields":["Lcom/tencent/mm/storage/BaseMsgInfo;"],
             "anyOf":[
               {"strings":["insert message"]},
               {"invokes":["Lcom/x/A;->b()V"]}
             ],
             "noneOf":[{"strings":["log"]}]}
        """)
        assertEquals(2, rule.anyOf.size)
        assertEquals(1, rule.noneOf.size)
        assertEquals(listOf("Lcom/tencent/mm/storage/BaseMsgInfo;"), rule.usingFields)
        assertEquals("message_insert/anyOf0", rule.anyOf[0].id)
        assertEquals("message_insert/noneOf0", rule.noneOf[0].id)
        assertTrue(rule.usable())
    }

    @Test
    fun singleEvidenceGroupIsRejected() {
        try {
            parse("""{"id":"a","name":"a","classStrings":["X"],"anyOf":[{"strings":["s"]}]}""")
            fail("单组 anyOf 应当报错")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("anyOf"))
        }
    }

    @Test
    fun nestedEvidenceGroupsAreRejected() {
        try {
            parse("""{"id":"a","name":"a","classStrings":["X"],
                     "anyOf":[{"strings":["s"],"anyOf":[{"strings":["x"]},{"strings":["y"]}]},
                              {"strings":["t"]}]}""")
            fail("嵌套 anyOf 应当报错")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("嵌套"))
        }
    }

    @Test
    fun fieldConditionNeedsNarrowedScope() {
        try {
            parse("""{"id":"a","name":"a","usingFields":["Lcom/x/Y;"]}""")
            fail("缺少收窄范围应当报错")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("usingFields"))
        }
    }

    @Test
    fun legacyRuleWithoutEvidenceGroupsStaysUnchanged() {
        val rule = parse("""{"id":"old","name":"旧规则","classStrings":["MicroMsg.X"],"methodName":"initView"}""")
        assertTrue(rule.anyOf.isEmpty())
        assertTrue(rule.noneOf.isEmpty())
        assertTrue(rule.usingFields.isEmpty())
        assertNull(rule.paramCount)
        assertEquals("initView", rule.methodName)
    }
}
