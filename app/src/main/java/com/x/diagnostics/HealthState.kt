package com.x.diagnostics

/** 功能健康状态。 */
enum class HealthState(private val text: String) {
    UNRECORDED("未记录"),
    READY("就绪"),
    TRIGGERED("已触发"),
    DISABLED("已关闭"),
    TARGET_MISSING("目标缺失"),
    PARTIAL("部分可用"),
    DEFERRED("等待宿主"),
    ERROR("异常");

    /** 状态名称。 */
    fun label(): String = text

    companion object {
        /** 从配置值解析状态。 */
        fun from(value: String?): HealthState = when (value?.lowercase()) {
            "ready" -> READY
            "triggered" -> TRIGGERED
            "disabled" -> DISABLED
            "target_missing" -> TARGET_MISSING
            "partial" -> PARTIAL
            "deferred" -> DEFERRED
            "error" -> ERROR
            else -> UNRECORDED
        }
    }
}
