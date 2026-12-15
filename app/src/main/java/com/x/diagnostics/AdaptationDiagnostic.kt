package com.x.diagnostics

/** 当前进程的完整适配诊断。 */
data class AdaptationDiagnostic(
        val report: String,
        val facts: AdaptationFacts,
        val issues: List<AdaptationIssue>,
        val history: AdaptationHistory? = null
) {
    fun text(): String = buildString {
        append(report)
        if (facts.rows.isNotEmpty()) {
            append("\n\n适配事实：")
            facts.rows.forEach { row ->
                append('\n').append(row.title).append('：').append(row.value)
            }
        }
        append("\n\n适配问题：").append(issues.size).append(" 项")
        issues.sortedBy { it.expected }.forEach { issue ->
            append("\n[").append(issue.state).append("] ").append(issue.id)
            if (issue.name.isNotBlank()) append("（").append(issue.name).append('）')
            if (issue.detail.isNotBlank()) append('：').append(issue.detail)
        }
    }
}

/** 当前检查与最近一次完整通过的时间。 */
data class AdaptationHistory(val reason: String, val checkedAt: Long, val passedAt: Long) {
    fun display(): String {
        val format = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.ROOT)
        val last = if (passedAt == 0L) "暂无" else format.format(java.util.Date(passedAt))
        return "$reason · ${format.format(java.util.Date(checkedAt))}\n最近全部通过 · $last"
    }
}
