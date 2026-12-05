package com.x.ui

import com.x.diagnostics.DiagnosticsSnapshot

/** 首页只读的适配摘要。 */
internal data class RecentAdaptationFacts(
        val resolution: String = "未记录",
        val missing: String = "未记录",
        val missingAttention: Boolean = false,
        val drift: String = "未记录",
        val driftAttention: Boolean = false,
        val duration: String = "未记录"
)

private const val MISSING_PREFIX = "缺少 "
private const val MISSING_SHOWN = 3

internal fun recentAdaptationFacts(snapshot: DiagnosticsSnapshot?): RecentAdaptationFacts {
    if (snapshot?.isPresent != true) return RecentAdaptationFacts()
    val resolved = snapshot.targetResolved
    val total = snapshot.targetCount
    val resolution = if (resolved != null && total != null && resolved >= 0 && total >= resolved) {
        "$resolved / $total 项"
    } else "未记录"
    val missingNames = snapshot.blocked.values
            .flatMap { it.removePrefix(MISSING_PREFIX).split('、') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    return RecentAdaptationFacts(
            resolution = resolution,
            missing = when {
                missingNames.isEmpty() -> "无缺失"
                missingNames.size <= MISSING_SHOWN ->
                    MISSING_PREFIX + missingNames.joinToString("、")
                else -> MISSING_PREFIX + missingNames.take(MISSING_SHOWN).joinToString("、") +
                        " 等 ${missingNames.size} 项"
            },
            missingAttention = missingNames.isNotEmpty(),
            drift = when {
                snapshot.targetDrift > 0 -> "${snapshot.targetDrift} 项变动"
                resolution != "未记录" -> "无变动"
                else -> "未记录"
            },
            driftAttention = snapshot.targetDrift > 0,
            duration = parseCostText(snapshot.parseCostMs, snapshot.slowFrames)
    )
}
