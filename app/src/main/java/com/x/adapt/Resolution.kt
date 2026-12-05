package com.x.adapt

import com.x.compat.HostAdapter

/**
 * 一次适配解析的结果：成功时带已校验的目标集，失败时带原因与逐项目标记录。
 *
 * 目标值统一按列表交付：单值目标一个元素，多值目标全部元素。
 */
class Resolution private constructor(
        val adapter: HostAdapter?,
        val targets: Map<String, List<Any>>,
        val failures: List<String>,
        val report: TargetReport,
        /** 主解析未命中的目标可再解析一次，供功能安装时补救。 */
        val fallback: TargetFallback? = null
) {

    /** 解析是否可用于安装功能。 */
    val isSuccess: Boolean
        get() = failures.isEmpty()


    /** 摘要，供设置页与日志展示。 */
    fun summary(): String =
            if (isSuccess) report.summary() else "目标缺失 ${failures.size} 项"

    companion object {

        /** 解析成功。 */
        fun success(
                adapter: HostAdapter,
                result: TargetRegistry.Result,
                fallback: TargetFallback? = null
        ): Resolution {
            val targets = LinkedHashMap<String, List<Any>>()
            for ((id, target) in result.targets()) {
                if (!target.isResolved) continue
                targets[id] = when (val value = target.value) {
                    null -> emptyList()
                    is List<*> -> value.filterNotNull()
                    else -> listOf(value)
                }
            }
            return Resolution(adapter, targets, emptyList(), result.report, fallback)
        }

        /** 解析失败。 */
        fun failure(
                adapter: HostAdapter?,
                failures: List<String>,
                report: TargetReport = TargetReport(),
                fallback: TargetFallback? = null
        ): Resolution = Resolution(adapter, emptyMap(), failures, report, fallback)
    }
}
