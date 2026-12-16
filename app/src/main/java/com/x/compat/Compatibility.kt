package com.x.compat

import com.x.adapt.AdaptRequest
import com.x.adapt.HostAdapters
import com.x.adapt.Resolution
import com.x.adapt.TargetStatus
import com.x.adapt.TargetReport
import com.x.host.HostProfile
import com.x.host.HostVersion
import com.x.rule.RuleSelection
import com.x.rule.RuleSet

/** 适配状态。 */
enum class CompatibilityStatus(private val text: String) {
    UNVERIFIED("尚未检查"),
    AUTO("完全适配"),
    PARTIAL("部分适配"),
    UNSUPPORTED("无法适配");

    /** 状态名称。 */
    fun label(): String = text

    /** 是否允许使用宿主接口。 */
    fun allowsHostInternals(): Boolean = this == AUTO || this == PARTIAL
}

/** 宿主适配入口。 */
interface HostAdapter {

    /** 宿主编号，与 HostProfile.id 一致。 */
    val hostId: String

    /** 按最近一次解析结果返回状态。 */
    fun statusFor(version: HostVersion): CompatibilityStatus

    /** 是否适用于该宿主版本。 */
    fun appliesTo(version: HostVersion): Boolean

    /**
     * 解析目标。不抛异常，失败信息放在 [Resolution.failures]。
     */
    fun open(request: AdaptRequest): Resolution
}

/** 适配入口解析。 */
object CompatibilityResolver {

    /** 按本轮目标交付结果判定运行时适配状态：接口全部命中即生效，与宿主版本号无关。 */
    internal fun runtimeStatus(version: HostVersion, ruleSet: RuleSet, report: TargetReport): CompatibilityStatus {
        if (!version.isKnown) return CompatibilityStatus.UNVERIFIED
        if (report.count(TargetStatus.RESOLVED) == 0) return CompatibilityStatus.UNSUPPORTED
        if (report.blockingUnresolvedIds().isNotEmpty() || ruleSet.conflictIds.isNotEmpty()) {
            return CompatibilityStatus.PARTIAL
        }
        return CompatibilityStatus.AUTO
    }

    /** 按宿主与版本返回适配入口。 */
    fun resolve(profile: HostProfile?, version: HostVersion?): HostAdapter? {
        if (profile == null || version == null || !version.isKnown) return null
        val adapter = HostAdapters.of(profile) ?: return null
        return if (adapter.appliesTo(version)) adapter else null
    }

    /** 按本次目标报告判定兼容状态，可选缺失不影响结论。 */
    fun statusFor(selection: RuleSelection, resolution: Resolution?): CompatibilityStatus {
        if (selection.versionCode == null) return CompatibilityStatus.UNVERIFIED
        if (resolution == null || resolution.adapter?.hostId != selection.ruleSet.hostId) {
            return CompatibilityStatus.UNVERIFIED
        }
        if (!resolution.isSuccess) return CompatibilityStatus.UNSUPPORTED
        val entries = resolution.report.entries()
        val resolvedIds = entries.filter { it.status == TargetStatus.RESOLVED }.mapTo(HashSet()) { it.id }
        if (resolvedIds.isEmpty()) return CompatibilityStatus.UNSUPPORTED
        val incomplete = selection.ruleSet.rules.any { it.id !in resolvedIds } ||
                selection.conflictIds.isNotEmpty() || entries.any {
                    it.status != TargetStatus.RESOLVED && it.status != TargetStatus.OPTIONAL_MISSING
                }
        return if (incomplete) CompatibilityStatus.PARTIAL else CompatibilityStatus.AUTO
    }
}
