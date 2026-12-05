package com.x.diagnostics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 单个功能的运行状态。 */
data class FeatureHealth(
        val id: String,
        val title: String,
        val state: HealthState,
        val hits: Long,
        val failures: Long,
        val error: String,
        /** 已保存的统计更新时间，0 表示未记录。 */
        val lastSeenAt: Long = 0L,
        /** 留下记录的进程短名，用来区分计数来自哪个进程。 */
        val procs: List<String> = emptyList()
) {
    /** 设置页展示用的统计更新时间，未记录返回空串。 */
    fun lastSeenLabel(): String {
        if (lastSeenAt <= 0L) return ""
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(lastSeenAt))
    }
}

/** 需要列入问题清单的功能健康状态。 */
fun HealthState.isIssue(): Boolean = this == HealthState.ERROR || this == HealthState.PARTIAL ||
        this == HealthState.TARGET_MISSING || this == HealthState.DEFERRED
