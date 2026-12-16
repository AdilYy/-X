package com.x.diagnostics

import com.x.adapt.ResolutionSource
import com.x.adapt.TargetReport
import com.x.compat.CompatibilityStatus
import com.x.feature.InstallReport
import com.x.feature.qq.QqFeatures
import com.x.feature.wechat.WeChatFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 适配失败提示与环境指纹。 */
class AdaptationResultTest {
    private fun result(
            status: CompatibilityStatus = CompatibilityStatus.AUTO,
            targets: TargetReport = TargetReport(),
            failures: List<String> = emptyList(),
            rulesVersion: Int = 1,
            environment: String = "base"
    ) = AdaptationCheck.Result(
            hostId = "wechat", hostLabel = "8.0.80(3220)", moduleVersion = "test", moduleStamp = "test",
            status = status.label(), adaptation = targets.summary(),
            report = InstallReport(emptySet(), emptyMap(), emptyMap()), missing = emptyList(),
            literalIds = emptyList(), ready = 0, triggered = 0, hotUpdate = "正常加载",
            targets = targets, rulesVersion = rulesVersion, environment = environment, failures = failures
    )

    @Test
    fun recheckKeepsDeferredReasons() {
        val deferred = mapOf("pending" to "等待宿主就绪")
        val initial = result().copy(report = InstallReport(emptySet(), emptyMap(), emptyMap(), deferred = deferred))
        val updated = initial.rechecked(TargetReport(), emptyList(), "正常", "new")
        assertEquals(deferred, updated.report.deferred)
        assertTrue(updated.waitingFeatures.isEmpty())
    }

    @Test
    fun optionalMissingDoesNotBlockButUnresolvedTargetsDo() {
        assertTrue(result().isHealthy)
        val optional = result(targets = TargetReport().apply {
            optionalMissing("optional", "missing", "可选目标")
        })
        assertTrue(optional.isHealthy)
        assertTrue(optional.issues.isNotEmpty())
        for (targets in listOf(
                TargetReport().apply { blocked("blocked", "依赖未定位", "阻塞目标") },
                TargetReport().apply { ambiguous("ambiguous", "multiple", "歧义目标") }
        )) {
            assertFalse(result(targets = targets).isHealthy)
            assertTrue(result(targets = targets).issues.isNotEmpty())
        }
        assertFalse(result(status = CompatibilityStatus.PARTIAL).isHealthy)
        assertFalse(result(failures = listOf("索引内存不足")).isHealthy)
    }

    @Test
    fun rulesPatchAndFailureIdentityInvalidateNoticeDeduplication() {
        val first = result().fingerprint()
        assertNotEquals(first, result(rulesVersion = 2).fingerprint())
        assertNotEquals(first, result(environment = "patch-a").fingerprint())
        assertNotEquals(first, result(failures = listOf("DexSQL 不可用")).fingerprint())
        val left = TargetReport().apply { optionalMissing("left", "missing", "") }
        val right = TargetReport().apply { optionalMissing("right", "missing", "") }
        assertNotEquals(result(targets = left).fingerprint(), result(targets = right).fingerprint())
    }

    @Test
    fun factsIncludeFeatureAndInterfaceDetailsWithoutChangingIssueSemantics() {
        val feature = WeChatFeatures.ANTI_REVOKE
        val targets = TargetReport().apply {
            resolved("revoke_entry", ResolutionSource.AUTO, "Lcom/tencent/mm/Revoke;->on", emptyList(), "撤回入口")
        }
        val result = result(targets = targets).copy(
                enabledFeatures = setOf(feature.id),
                report = InstallReport(setOf(feature.id), emptyMap(), emptyMap())
        )
        val row = result.facts().rows.first { it.title == "功能 · ${feature.label}" }
        assertTrue(row.value.startsWith("已开启"))
        assertTrue(row.value.contains("撤回入口"))
        assertTrue(row.value.contains("revoke_entry"))
        assertTrue(row.value.contains("命中"))
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun featureFactsMatchFeatureList() {
        val rows = result().facts().rows.filter { it.title.startsWith("功能 ·") }
        assertEquals(WeChatFeatures.all.size, rows.size)
        assertTrue(rows.any { it.title == "功能 · ${WeChatFeatures.ANTI_REVOKE.label}" })
    }

    @Test
    fun reportNamesCurrentCompatibilityStatus() {
        val targets = TargetReport().apply {
            resolved("anchor", ResolutionSource.AUTO, "descriptor", emptyList(), "")
        }
        assertEquals("尚未检查", CompatibilityStatus.UNVERIFIED.label())
        assertEquals("完全适配", CompatibilityStatus.AUTO.label())
        assertEquals("部分适配", CompatibilityStatus.PARTIAL.label())
        assertEquals("无法适配", CompatibilityStatus.UNSUPPORTED.label())
        CompatibilityStatus.values().forEach { assertEquals(4, it.label().length) }
        val auto = result(status = CompatibilityStatus.AUTO, targets = targets)
        assertTrue(auto.body().contains("完全适配"))
        assertTrue(auto.facts().rows.any { it.title == "适配状态" && it.value == "完全适配" })
    }

    @Test
    fun optionalAndDisabledFeatureProblemsRemainInDetailsWithoutAutomaticAttention() {
        val feature = WeChatFeatures.ANTI_REVOKE
        val targets = TargetReport().apply {
            feature.requiredTargets.forEach { blocked(it, "未定位", it) }
            optionalMissing("optional", "缺少可选接口", "可选目标")
        }
        val disabled = result(targets = targets).copy(
                enabledFeatures = emptySet(),
                report = InstallReport(emptySet(), mapOf(feature.id to "目标缺失"), emptyMap())
        )
        assertFalse(disabled.requiresAttention)
        assertTrue(disabled.issues.isNotEmpty())
        assertTrue(disabled.copy(enabledFeatures = setOf(feature.id)).requiresAttention)
        val optionalOnly = result(targets = TargetReport().apply {
            optionalMissing(feature.requiredTargets.first(), "可选", "可选")
        }).copy(enabledFeatures = setOf(feature.id))
        assertFalse(optionalOnly.requiresAttention)
    }

    @Test
    fun enabledInstallFailuresAndPartialInstallationsTriggerAttention() {
        val feature = WeChatFeatures.ANTI_REVOKE
        val failures = result().copy(enabledFeatures = setOf(feature.id),
                report = InstallReport(emptySet(), emptyMap(), mapOf(feature.id to "安装异常")))
        assertTrue(failures.requiresAttention)
        val partial = failures.copy(report = InstallReport(setOf(feature.id), emptyMap(), emptyMap(),
                partial = mapOf(feature.id to "一个钩子未装上")))
        assertTrue(partial.requiresAttention)
        assertFalse(partial.copy(enabledFeatures = emptySet()).requiresAttention)
    }

    @Test
    fun partialRecheckRefreshesMissingDetailsFactsAndRestartFeaturesTogether() {
        val recovered = WeChatFeatures.ANTI_REVOKE
        val unavailable = WeChatFeatures.TYPING_REPORT_BLOCK
        val initialTargets = TargetReport().apply {
            (recovered.requiredTargets + unavailable.requiredTargets).distinct().forEach { missing(it, "缺失", it) }
        }
        val initial = result(targets = initialTargets).copy(
                enabledFeatures = setOf(recovered.id, unavailable.id),
                report = InstallReport(emptySet(), mapOf(recovered.id to "缺失", unavailable.id to "缺失"), emptyMap())
        )
        val targets = TargetReport().apply {
            recovered.requiredTargets.forEach { resolved(it, ResolutionSource.AUTO, "descriptor", emptyList(), it) }
            unavailable.requiredTargets.filter { it !in recovered.requiredTargets }.forEach { missing(it, "仍缺失", it) }
        }
        val updated = initial.rechecked(targets, emptyList(), CompatibilityStatus.PARTIAL.label(), "new-scope")
        assertEquals(setOf(recovered.id), updated.waitingFeatures)
        assertTrue(updated.requiresAttention)
        assertFalse(updated.issues.any { it.id == recovered.id || it.id in recovered.requiredTargets })
        assertTrue(updated.issues.any { it.id == unavailable.id })
        assertTrue(updated.facts().rows.any { it.title == "待重启生效" && it.value.contains(recovered.label) })
        assertTrue(updated.body().contains(recovered.label))
        assertEquals(targets.unresolvedIds(), updated.missing)
    }

    @Test
    fun targetRecoveryDoesNotEraseRealHookFailuresOrRestartDisabledFeatures() {
        val feature = WeChatFeatures.ANTI_REVOKE
        val targets = TargetReport().apply {
            feature.requiredTargets.forEach { resolved(it, ResolutionSource.AUTO, "descriptor", emptyList(), it) }
        }
        val failed = result().copy(enabledFeatures = setOf(feature.id),
                report = InstallReport(emptySet(), emptyMap(), mapOf(feature.id to "安装失败")))
                .rechecked(targets, emptyList(), CompatibilityStatus.AUTO.label(), "base")
        assertTrue(failed.requiresAttention)
        assertTrue(failed.waitingFeatures.isEmpty())
        val disabled = failed.copy(enabledFeatures = emptySet(),
                report = InstallReport(emptySet(), mapOf(feature.id to "缺失"), emptyMap()))
                .rechecked(targets, emptyList(), CompatibilityStatus.AUTO.label(), "base")
        assertTrue(disabled.waitingFeatures.isEmpty())
        assertFalse(disabled.requiresAttention)
    }

    @Test
    fun restartRecommendationRequiresAnInstalledEnabledAnchoredFeature() {
        val feature = WeChatFeatures.ANTI_REVOKE
        val targets = TargetReport().apply {
            feature.requiredTargets.forEach { resolved(it, ResolutionSource.AUTO, "descriptor", emptyList(), it) }
        }
        val active = result(targets = targets).copy(enabledFeatures = setOf(feature.id),
                report = InstallReport(setOf(feature.id), emptyMap(), emptyMap()))
        assertTrue(active.restartRelevant)
        assertFalse(active.copy(enabledFeatures = emptySet()).restartRelevant)
        assertFalse(active.copy(report = InstallReport(emptySet(), mapOf(feature.id to "缺失"), emptyMap())).restartRelevant)
        assertFalse(active.copy(report = InstallReport(setOf(feature.id), emptyMap(), emptyMap(), setOf(feature.id))).restartRelevant)
    }

    @Test
    fun restartRecommendationCoversFeaturesWithOptionalAnchorsOnly() {
        val feature = QqFeatures.ANTI_RECALL
        val anchor = feature.optionalTargets.first()
        val targets = TargetReport().apply {
            resolved(anchor, ResolutionSource.AUTO, "descriptor", emptyList(), anchor)
        }
        val active = result(targets = targets).copy(
                hostId = QqFeatures.HOST_ID,
                enabledFeatures = setOf(feature.id),
                report = InstallReport(setOf(feature.id), emptyMap(), emptyMap()))
        assertTrue(active.restartRelevant)
        assertFalse(active.copy(targets = TargetReport()).restartRelevant)
    }

    @Test
    fun advisoryCacheMissesDoNotTurnDisabledFeatureIssuesIntoAutomaticAlerts() {
        val feature = WeChatFeatures.ANTI_REVOKE
        val advisory = result(failures = listOf("自动重查仅核对已有缓存")).copy(
                enabledFeatures = setOf(feature.id))
        assertFalse(advisory.requiresAttention)
        assertTrue(advisory.copy(environmentIncomplete = true).requiresAttention)
        assertFalse(advisory.copy(environmentIncomplete = true, enabledFeatures = emptySet()).requiresAttention)
        assertNotEquals(advisory.fingerprint(), advisory.copy(enabledFeatures = emptySet()).fingerprint())
    }
}
