package com.x.diagnostics

import android.content.SharedPreferences
import com.x.feature.FeatureRegistry

/** 设置页读取的诊断快照。 */
data class DiagnosticsSnapshot(
        val version: String = "",
        val framework: String = "",
        val adaptation: String = "",
        val status: String = "",
        val targetSummary: String = "",
        val targets: String = "",
        val targetResolved: Int? = null,
        val targetCount: Int? = null,
        val optionalMissing: String = "",
        val checkedAt: String = "",
        val source: AdaptSource = AdaptSource.NONE,
        val cached: Int = 0,
        val scanned: Int = 0,
        val targetDrift: Int = 0,
        val targetDriftDetail: String = "",
        val parseCostMs: Long = 0L,
        val slowFrames: Int = 0,
        val dexCostMs: Long = 0L,
        val dexNativeMb: Long = 0L,
        val features: List<FeatureHealth> = emptyList(),
        val blocked: Map<String, String> = emptyMap()
) {
    /** 是否已采集过。 */
    val isPresent: Boolean get() = version.isNotEmpty()

    companion object {
        /** 从诊断配置读取快照，功能列表只取该宿主自己的条目。 */
        fun read(preferences: SharedPreferences?, hostId: String): DiagnosticsSnapshot? {
            if (preferences == null) return null
            return try {
                val values = preferences.all
                fun text(key: String): String = values[key] as? String ?: ""
                fun long(key: String): Long = values[key] as? Long ?: 0L
                fun int(key: String): Int = values[key] as? Int ?: 0
                val version = text(XDiagnostics.KEY_VERSION)
                if (version.isEmpty()) return null
                val specs = FeatureRegistry.of(hostId)
                val health = specs.map { spec ->
                    val procs = XDiagnostics.procHealth(values, spec.id)
                    val sharedState = HealthState.from(
                            text(XDiagnostics.stateKey(spec.id))
                    )
                    val procHits = procs.sumOf { it.hits }
                    val procFailures = procs.sumOf { it.failures }
                    val procError = procs.firstOrNull { it.error.isNotEmpty() }?.error.orEmpty()
                    FeatureHealth(
                            id = spec.id,
                            title = spec.label,
                            state = mergeState(sharedState, procs),
                            // 多进程各记各的，页面显示总和；没有分进程记录时退回旧的总账。
                            hits = if (procHits > 0L) procHits else
                                long(XDiagnostics.hitsKey(spec.id)),
                            failures = if (procFailures > 0L) procFailures else
                                long(XDiagnostics.failuresKey(spec.id)),
                            error = if (procError.isNotEmpty()) procError else
                                text(XDiagnostics.errorKey(spec.id)),
                            lastSeenAt = maxOf(
                                    procs.maxOfOrNull { it.seen } ?: 0L,
                                    long(XDiagnostics.lastSeenKey(spec.id))
                            ),
                            procs = procs.filter {
                                it.hits > 0L || it.failures > 0L ||
                                        it.state == HealthState.ERROR.name
                            }.map { it.tag }.sorted()
                    )
                }
                DiagnosticsSnapshot(
                        version = version,
                        framework = text(XDiagnostics.KEY_FRAMEWORK),
                        adaptation = text(XDiagnostics.KEY_ADAPTER),
                        status = text(XDiagnostics.KEY_STATUS),
                        targetSummary = text(XDiagnostics.KEY_TARGET_SUMMARY),
                        targets = text(XDiagnostics.KEY_TARGETS),
                        targetResolved = values[XDiagnostics.KEY_ANCHOR_RESOLVED] as? Int,
                        targetCount = values[XDiagnostics.KEY_ANCHOR_CANDIDATES] as? Int,
                        optionalMissing = text(XDiagnostics.KEY_TARGET_OPTIONAL_MISSING),
                        checkedAt = text(XDiagnostics.KEY_CHECKED_AT),
                        source = AdaptSource.from(
                                text(XDiagnostics.KEY_ADAPT_SOURCE)
                        ),
                        cached = int(XDiagnostics.KEY_ADAPT_CACHED),
                        scanned = int(XDiagnostics.KEY_ADAPT_SCANNED),
                        targetDrift = int(XDiagnostics.KEY_TARGET_DRIFT),
                        targetDriftDetail = text(XDiagnostics.KEY_TARGET_DRIFT_DETAIL),
                        parseCostMs = long(XDiagnostics.KEY_PARSE_COST),
                        slowFrames = int(XDiagnostics.KEY_PARSE_SLOW_FRAMES),
                        dexCostMs = long(XDiagnostics.KEY_DEX_COST),
                        dexNativeMb = long(XDiagnostics.KEY_DEX_NATIVE),
                        features = health,
                        blocked = specs.mapNotNull { spec ->
                            val reason = text(XDiagnostics.blockedKey(spec.id))
                            if (reason.isEmpty()) null else spec.id to reason
                        }.toMap()
                )
            } catch (_: Throwable) {
                null
            }
        }

        /** 跨进程汇总当前异常，功能开关单独显示。 */
        private fun mergeState(
                shared: HealthState,
                procs: List<XDiagnostics.ProcHealth>
        ): HealthState = when {
            shared == HealthState.TARGET_MISSING -> shared
            shared == HealthState.ERROR || procs.any { it.state == HealthState.ERROR.name } -> HealthState.ERROR
            procs.any { it.state == HealthState.TARGET_MISSING.name } -> HealthState.TARGET_MISSING
            shared == HealthState.PARTIAL || procs.any { it.state == HealthState.PARTIAL.name } -> HealthState.PARTIAL
            procs.any { it.state == HealthState.DEFERRED.name } -> HealthState.DEFERRED
            else -> shared
        }
    }
}
