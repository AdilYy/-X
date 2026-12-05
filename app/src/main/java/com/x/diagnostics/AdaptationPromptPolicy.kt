package com.x.diagnostics

/** 适配报告与重启提示的触发条件。 */
internal object AdaptationPromptPolicy {
    fun shouldReport(healthy: Boolean, fingerprint: String, acknowledged: String): Boolean =
            !healthy && fingerprint != acknowledged

    fun installedLate(indexed: Boolean, resolved: Int, firstResumeAt: Long): Boolean =
            indexed && resolved > 0 && firstResumeAt > 0L

    fun shouldSuggestRestart(installedLate: Boolean, hasInstalledAnchoredFeature: Boolean): Boolean =
            installedLate && hasInstalledAnchoredFeature

}
