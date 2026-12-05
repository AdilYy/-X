package com.x.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestartAttemptTest {
    @Test
    fun failedSaveDoesNotScheduleConsumeReportOrExit() {
        val attempt = RestartAttempt()
        val calls = mutableListOf<String>()
        assertFalse(attempt.run({ false }, { calls.add("schedule"); true },
                { calls.add("consume") }, { calls.add("exit") }))
        assertTrue(calls.isEmpty())
        assertTrue(attempt.run({ true }, { true }, {}, {}))
    }

    @Test
    fun failedReopenKeepsReportAndCurrentProcessAndAllowsRetry() {
        val attempt = RestartAttempt()
        val calls = mutableListOf<String>()
        assertFalse(attempt.run({ calls.add("save"); true }, { calls.add("schedule"); false },
                { calls.add("consume") }, { calls.add("exit") }))
        assertEquals(listOf("save", "schedule"), calls)
        assertTrue(attempt.run({ true }, { true }, { calls.add("consume") }, { calls.add("exit") }))
        assertEquals(listOf("save", "schedule", "consume", "exit"), calls)
    }

    @Test
    fun successfulRestartPreparesBeforeExitAndIgnoresRepeatedRequests() {
        val attempt = RestartAttempt()
        val calls = mutableListOf<String>()
        assertTrue(attempt.run({ calls.add("save"); true }, { calls.add("schedule"); true },
                { calls.add("consume") }, { calls.add("exit") }))
        assertEquals(listOf("save", "schedule", "consume", "exit"), calls)
        assertFalse(attempt.run({ error("duplicate") }, { true }, {}, {}))
    }

    @Test
    fun scheduleExceptionLeavesStateRetryable() {
        val attempt = RestartAttempt()
        val calls = mutableListOf<String>()
        runCatching { attempt.run({ true }, { error("alarm unavailable") },
                { calls.add("consume") }, { calls.add("exit") }) }
        assertTrue(calls.isEmpty())
        assertTrue(attempt.run({ true }, { true }, {}, {}))
    }
}
