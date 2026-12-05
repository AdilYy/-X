package com.x.ui

/** 适配弹窗的当前动作。 */
internal enum class AdaptationDialogAction { BACKGROUND, FINISHING, RESTART, DIAGNOSTICS, DONE }

internal fun adaptationDialogAction(
        parsing: Boolean,
        finishing: Boolean,
        needsRestart: Boolean,
        requiresAttention: Boolean
): AdaptationDialogAction = when {
    parsing && finishing -> AdaptationDialogAction.FINISHING
    parsing -> AdaptationDialogAction.BACKGROUND
    needsRestart -> AdaptationDialogAction.RESTART
    requiresAttention -> AdaptationDialogAction.DIAGNOSTICS
    else -> AdaptationDialogAction.DONE
}
