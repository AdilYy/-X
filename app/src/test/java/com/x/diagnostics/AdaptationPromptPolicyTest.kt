package com.x.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 进程内报告确认、扫描后的重启判定与重查改善。 */
class AdaptationPromptPolicyTest {
    @Test
    fun reportsOnlyDeduplicateAgainstCurrentProcessAcknowledgement() {
        assertTrue(AdaptationPromptPolicy.shouldReport(false, "environment-a", ""))
        assertFalse(AdaptationPromptPolicy.shouldReport(false, "environment-a", "environment-a"))
        assertTrue(AdaptationPromptPolicy.shouldReport(false, "environment-b", "environment-a"))
        assertFalse(AdaptationPromptPolicy.shouldReport(true, "environment-b", "environment-a"))
    }

    @Test
    fun successfulPartialAndFullScansAfterResumeNeedRestart() {
        assertTrue(AdaptationPromptPolicy.installedLate(true, 70, 1_000L))
        assertTrue(AdaptationPromptPolicy.installedLate(true, 1, 1_000L))
    }

    @Test
    fun cacheOnlyFailureAndPreResumeRunsDoNotForceRestart() {
        assertFalse(AdaptationPromptPolicy.installedLate(false, 70, 1_000L))
        assertFalse(AdaptationPromptPolicy.installedLate(true, 0, 1_000L))
        assertFalse(AdaptationPromptPolicy.installedLate(true, 70, 0L))
    }

    @Test
    fun lateScansWithoutActiveAnchoredFeaturesDoNotRecommendRestart() {
        assertTrue(AdaptationPromptPolicy.shouldSuggestRestart(true, true))
        assertFalse(AdaptationPromptPolicy.shouldSuggestRestart(true, false))
        assertFalse(AdaptationPromptPolicy.shouldSuggestRestart(false, true))
        assertFalse(AdaptationPromptPolicy.shouldSuggestRestart(false, false))
    }

}
