package com.x.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptationDialogActionTest {
    @Test fun parsingAndFinishingSuppressResultActions() {
        for (restart in listOf(false, true)) {
            for (attention in listOf(false, true)) {
                assertEquals(AdaptationDialogAction.BACKGROUND,
                        adaptationDialogAction(true, false, restart, attention))
                assertEquals(AdaptationDialogAction.FINISHING,
                        adaptationDialogAction(true, true, restart, attention))
            }
        }
    }

    @Test fun restartTakesPriorityOverAttention() {
        for (finishing in listOf(false, true)) {
            for (attention in listOf(false, true)) {
                assertEquals(AdaptationDialogAction.RESTART,
                        adaptationDialogAction(false, finishing, true, attention))
            }
        }
    }

    @Test fun onlyAttentionWithoutRestartOffersDiagnostics() {
        assertEquals(AdaptationDialogAction.DIAGNOSTICS,
                adaptationDialogAction(false, true, false, true))
        assertEquals(AdaptationDialogAction.DONE,
                adaptationDialogAction(false, true, false, false))
    }
}
