package com.x.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 规则按宿主版本过滤的单测。 */
class RuleVersionFilterTest {

    private fun set(origin: String, vararg rules: AnchorRule): RuleSet =
            RuleSet(1, "wechat", 1, origin, rules.toList(), null)

    /** 无版本字段时全版本生效。 */
    @Test
    fun keepsRuleWithoutVersionFields() {
        val rule = AnchorRule("plain", strings = listOf("x"))
        assertTrue(rule.matches(3220))
        assertTrue(rule.matches(4000))
        assertEquals(1, set("asset", rule).filterByVersion(3220).rules.size)
    }

    /** 最小版本只对新版本生效。 */
    @Test
    fun minVersionExcludesOlderHost() {
        val rule = AnchorRule("new_only", strings = listOf("x"), minVersionCode = 3221)
        assertFalse(rule.matches(3220))
        assertTrue(rule.matches(3221))
        assertTrue(set("local", rule).filterByVersion(3220).rules.isEmpty())
    }

    /** 最大版本只对老版本生效。 */
    @Test
    fun maxVersionExcludesNewerHost() {
        val rule = AnchorRule("old_only", strings = listOf("x"), maxVersionCode = 3220)
        assertTrue(rule.matches(3220))
        assertFalse(rule.matches(3221))
    }

    /** 版本不可读时仅使用共用规则。 */
    @Test
    fun unknownVersionOnlyKeepsSharedRules() {
        val rule = AnchorRule("new_only", strings = listOf("x"), minVersionCode = 3221)
        val shared = AnchorRule("shared", strings = listOf("shared"))
        val rules = set("local", rule, shared)
        assertEquals(listOf(shared), rules.filterByVersion(null).rules)
        assertEquals(listOf(shared), rules.filterByVersion(0).rules)
    }

    /** 过滤后规则集保留原版本号与来源。 */
    @Test
    fun filteredSetKeepsMetadata() {
        val source = RuleSet(1, "wechat", 19, "asset+local", emptyList(), null)
        val filtered = source.filterByVersion(3220)
        assertEquals(19, filtered.rulesVersion)
        assertEquals("asset+local", filtered.origin)
    }

    @Test
    fun exactThenNarrowRangeOverrideSharedRegardlessOfOrder() {
        val shared = AnchorRule("target", strings = listOf("shared"))
        val wide = shared.copy(strings = listOf("wide"), minVersionCode = 3100, maxVersionCode = 3500)
        val narrow = wide.copy(strings = listOf("narrow"), minVersionCode = 3210, maxVersionCode = 3220)
        val exact = narrow.copy(strings = listOf("exact"), minVersionCode = 3220)
        val candidates = listOf(wide, exact, shared, narrow)
        for (order in listOf(candidates, candidates.reversed())) {
            val rules = set("asset", *order.toTypedArray())
            assertEquals(listOf(exact), rules.selectForVersion(3220).ruleSet.rules)
            assertEquals(listOf(narrow), rules.selectForVersion(3210).ruleSet.rules)
            assertEquals(listOf(wide), rules.selectForVersion(3500).ruleSet.rules)
            assertEquals(listOf(shared), rules.selectForVersion(3501).ruleSet.rules)
        }
    }

    @Test
    fun equalPriorityOnlyRejectsConflictingIdAndDoesNotFallBackToShared() {
        val shared = AnchorRule("target", strings = listOf("shared"))
        val first = shared.copy(strings = listOf("first"), minVersionCode = 3218, maxVersionCode = 3220)
        val second = first.copy(strings = listOf("second"), minVersionCode = 3220, maxVersionCode = 3222)
        val unrelated = shared.copy(id = "unrelated")
        val rules = set("asset", shared, first, second, unrelated)
        val selection = rules.selectForVersion(3220)
        assertEquals(setOf("target"), selection.conflictIds)
        assertEquals(listOf(unrelated), selection.ruleSet.rules)
        val exact = first.copy(minVersionCode = 3220)
        val overridden = rules.copy(rules = rules.rules + exact).selectForVersion(3220)
        assertTrue(overridden.conflictIds.isEmpty())
        assertEquals(listOf(exact, unrelated), overridden.ruleSet.rules)
    }

    @Test
    fun registrationDoesNotPreventNewOrOldVersionOverrides() {
        val shared = AnchorRule("target", strings = listOf("shared"))
        val newer = shared.copy(strings = listOf("newer"), minVersionCode = 3220)
        val rules = set("asset", shared, newer)
        for (code in listOf(null, 0L)) {
            val selection = rules.selectForVersion(code)
            assertEquals(listOf(shared), selection.ruleSet.rules)
        }
        assertEquals(listOf(newer), rules.selectForVersion(3220).ruleSet.rules)
        assertEquals(listOf(newer), rules.selectForVersion(3221).ruleSet.rules)
        assertEquals(listOf(newer), rules.filterByVersion(3221).rules)
        assertEquals(listOf(shared), rules.filterByVersion(3200).rules)
    }

    @Test
    fun runtimeRejectsEqualPriorityConflictsRegardlessOfFileOrder() {
        val first = AnchorRule("target", strings = listOf("first"), minVersionCode = 3221)
        val second = first.copy(strings = listOf("second"))
        for (order in listOf(listOf(first, second), listOf(second, first))) {
            val filtered = set("asset", *order.toTypedArray()).filterByVersion(3300)
            assertTrue(filtered.rules.isEmpty())
            assertEquals(setOf("target"), filtered.conflictIds)
        }
    }
}
