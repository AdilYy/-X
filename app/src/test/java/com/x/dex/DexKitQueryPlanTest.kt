package com.x.dex

import com.x.rule.AnchorRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DexKitQueryPlanTest {
    @Test fun sharedClassStringsHaveOneSeedAcrossDifferentMethods() {
        val plan = DexKitQueryPlan(listOf(
                AnchorRule("resume", classStrings = listOf("Gallery"), methodName = "onResume"),
                AnchorRule("destroy", classStrings = listOf("Gallery"), methodName = "onDestroy")))
        assertEquals(1, plan.classes.size)
        assertTrue(plan.methods.isEmpty())
    }

    @Test fun exactAndSubstringQueriesRemainDistinct() {
        val plan = DexKitQueryPlan(listOf(
                AnchorRule("exact", strings = listOf("tag"), exactStrings = true),
                AnchorRule("contains", strings = listOf("tag"))))
        assertEquals(2, plan.methods.size)
        assertNotEquals(plan.methods[DexStringSeed.of(listOf("tag"), true)],
                plan.methods[DexStringSeed.of(listOf("tag"))])
    }

    @Test fun stringConditionOrderDoesNotDuplicateScans() {
        val plan = DexKitQueryPlan(listOf(
                AnchorRule("a", strings = listOf("tag", "body")),
                AnchorRule("b", strings = listOf("body", "tag", "tag"))))
        assertEquals(1, plan.methods.size)
    }

    @Test fun classStringsAndMethodStringsRemainIndependentConditions() {
        val plan = DexKitQueryPlan(listOf(AnchorRule("a", strings = listOf("tag"),
                classStrings = listOf("tag"), exactStrings = true)))
        assertEquals(setOf(DexStringSeed.of(listOf("tag"), true)), plan.methods.keys)
        assertEquals(setOf(DexStringSeed.of(listOf("tag"))), plan.classes.keys)
    }

    @Test fun nonStringRulesDoNotCreateFullScanStringGroups() {
        val plan = DexKitQueryPlan(listOf(AnchorRule("shape", methodName = "onCreate")))
        assertTrue(plan.methods.isEmpty())
        assertTrue(plan.classes.isEmpty())
    }

    @Test fun evidenceGroupsSeedTheirStringsAndClassesInOneBatch() {
        val plan = DexKitQueryPlan(listOf(AnchorRule(
                "insert",
                classStrings = listOf("MsgInfoStorage"),
                anyOf = listOf(
                        AnchorRule("a", strings = listOf("insert message")),
                        AnchorRule("b", strings = listOf("insert failed"), classStrings = listOf("MsgInfoStorage"))))))
        assertTrue(plan.methods.containsKey(DexStringSeed.of(listOf("insert message"))))
        assertTrue(plan.methods.containsKey(DexStringSeed.of(listOf("insert failed"))))
        assertEquals(1, plan.classes.size)
    }
}
