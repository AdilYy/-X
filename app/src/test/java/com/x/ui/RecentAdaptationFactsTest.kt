package com.x.ui

import com.x.diagnostics.DiagnosticsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentAdaptationFactsTest {
    @Test fun missingRecordLeavesEverythingUnrecorded() {
        assertEquals(RecentAdaptationFacts(), recentAdaptationFacts(null))
        assertEquals(RecentAdaptationFacts(), recentAdaptationFacts(DiagnosticsSnapshot()))
    }

    @Test fun resolutionNeedsBothCounts() {
        fun resolution(resolved: Int?, total: Int?) = recentAdaptationFacts(
                DiagnosticsSnapshot(version = "8.0.80", targetResolved = resolved, targetCount = total)
        ).resolution

        assertEquals("12 / 12 项", resolution(12, 12))
        assertEquals("11 / 12 项", resolution(11, 12))
        assertEquals("未记录", resolution(null, 12))
        assertEquals("未记录", resolution(12, null))
        assertEquals("未记录", resolution(13, 12))
        assertEquals("未记录", resolution(-1, 12))
    }

    @Test fun driftOnlyClaimsNoChangeWhenCountsAreKnown() {
        assertEquals("3 项变动", recentAdaptationFacts(DiagnosticsSnapshot(
                version = "8.0.80", targetDrift = 3
        )).drift)
        assertTrue(recentAdaptationFacts(DiagnosticsSnapshot(
                version = "8.0.80", targetDrift = 3
        )).driftAttention)
        assertEquals("无变动", recentAdaptationFacts(DiagnosticsSnapshot(
                version = "8.0.80", targetResolved = 12, targetCount = 12
        )).drift)
        assertEquals("未记录", recentAdaptationFacts(DiagnosticsSnapshot(version = "8.0.80")).drift)
        assertFalse(recentAdaptationFacts(DiagnosticsSnapshot(version = "8.0.80")).driftAttention)
    }

    @Test fun absentBlockedTargetsReadAsNoMissing() {
        val facts = recentAdaptationFacts(DiagnosticsSnapshot(version = "8.0.80"))
        assertEquals("无缺失", facts.missing)
        assertFalse(facts.missingAttention)
    }

    @Test fun blockedTargetsAreDeduplicatedAndListed() {
        val facts = recentAdaptationFacts(DiagnosticsSnapshot(
                version = "8.0.80",
                blocked = mapOf("a" to "缺少 cq3.r、f9.z", "b" to "缺少 cq3.r")
        ))
        assertEquals("缺少 cq3.r、f9.z", facts.missing)
        assertTrue(facts.missingAttention)
    }

    @Test fun moreThanThreeMissingTargetsCollapseIntoACount() {
        assertEquals("缺少 a、b、c 等 5 项", recentAdaptationFacts(DiagnosticsSnapshot(
                version = "8.0.80", blocked = mapOf("a" to "缺少 a、b、c、d、e")
        )).missing)
    }

    @Test fun parseCostKeepsMillisecondsSecondsAndSlowFrames() {
        fun duration(millis: Long, slowFrames: Int = 0) = recentAdaptationFacts(
                DiagnosticsSnapshot(version = "8.0.80", parseCostMs = millis, slowFrames = slowFrames)
        ).duration

        assertEquals("未记录", duration(0L))
        assertEquals("420 毫秒", duration(420L))
        assertEquals("1.5 秒", duration(1_500L))
        assertEquals("1.2 秒 · 卡顿 3 帧", duration(1_240L, 3))
    }
}
