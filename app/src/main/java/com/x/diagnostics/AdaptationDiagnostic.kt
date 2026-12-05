package com.x.diagnostics

/** 当前进程的完整适配诊断。 */
data class AdaptationDiagnostic(
        val report: String,
        val facts: AdaptationFacts,
        val issues: List<AdaptationIssue>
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
