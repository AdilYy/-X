package com.x.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataOperationProgressTest {
    @Test fun modalAdaptationHasNoSecondPageProgress() {
        for (label in listOf("检查当前版本适配", "强制重查当前版本")) {
            val data = DataUi(operation = label, operationInDialog = true)
            assertFalse(data.showInlineProgress)
            assertTrue(data.operation.isNotEmpty())
            assertFalse(data.copy(databaseBytes = 1024).showInlineProgress)
        }
    }

    @Test fun cleanupRetainsVisiblePageProgress() {
        assertTrue(DataUi(operation = "恢复原文").showInlineProgress)
    }

    @Test fun idlePageNeverShowsProgress() {
        assertFalse(DataUi().showInlineProgress)
        assertFalse(DataUi(operationInDialog = true).showInlineProgress)
    }
}
