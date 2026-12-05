package com.x.ui

import com.x.diagnostics.AdaptationDiagnostic
import com.x.diagnostics.AdaptationFacts
import com.x.diagnostics.AdaptationIssue
import com.x.diagnostics.DiagnosticsSnapshot
import com.x.diagnostics.FeatureHealth
import com.x.diagnostics.HealthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsOverviewTest {
    private fun health(
            id: String,
            state: HealthState,
            error: String = "",
            failures: Long = 0L
    ) = FeatureHealth(id, "功能$id", state, 0L, failures, error)

    @Test fun normalAndDisabledFeaturesDoNotCreateIssues() {
        val snapshot = DiagnosticsSnapshot(features = listOf(
                health("a", HealthState.READY),
                health("b", HealthState.TRIGGERED),
                health("c", HealthState.DISABLED),
                health("d", HealthState.UNRECORDED)
        ))
        assertTrue(diagnosticsIssues(snapshot).isEmpty())
        assertEquals("正常 2 项 · 已关闭 1 项 · 未记录 1 项", diagnosticsFeatureSummary(snapshot.features))
    }

    @Test fun featureErrorAndBlockedReasonShareOneIssue() {
        val snapshot = DiagnosticsSnapshot(
                features = listOf(health("a", HealthState.TARGET_MISSING, " 缺少接口 ")),
                blocked = mapOf("a" to "缺少接口")
        )
        assertEquals(listOf(DiagnosticsIssue("功能a", "目标缺失；缺少接口")), diagnosticsIssues(snapshot))
    }

    @Test fun blockedReadyFeatureRetainsItsReason() {
        val snapshot = DiagnosticsSnapshot(
                features = listOf(health("a", HealthState.READY)),
                blocked = mapOf("a" to "需要重新适配")
        )
        assertEquals(listOf(DiagnosticsIssue("功能a", "需要重新适配")), diagnosticsIssues(snapshot))
    }

    @Test fun blockedFeatureMissingFromHealthIsStillVisible() {
        val snapshot = DiagnosticsSnapshot(blocked = mapOf("unknown" to "接口不可用", "empty" to " "))
        assertEquals(listOf(DiagnosticsIssue("unknown", "接口不可用")), diagnosticsIssues(snapshot))
    }

    @Test fun recoveredFeatureDoesNotAlertForHistoricalFailures() {
        val snapshot = DiagnosticsSnapshot(features = listOf(health("a", HealthState.READY, failures = 9L)))
        assertTrue(diagnosticsIssues(snapshot).isEmpty())
    }

    @Test fun adaptationWarningsRemainSeparateFromFeatureIssues() {
        val snapshot = DiagnosticsSnapshot(
                targetDrift = 2,
                optionalMissing = "可选接口甲",
                features = listOf(health("a", HealthState.ERROR, "安装失败"), health("b", HealthState.PARTIAL))
        )
        assertEquals(listOf("功能a", "功能b", "接口变化", "未命中接口"),
                diagnosticsIssues(snapshot).map { it.title })
        assertEquals("需关注 2 项", diagnosticsFeatureSummary(snapshot.features))
    }

    @Test fun emptyHealthIsNotShownAsZeroHealthyFeatures() {
        assertEquals("尚无运行记录", diagnosticsFeatureSummary(emptyList()))
    }

    @Test fun featureDetailsIncludeStateCountsErrorsAndBlockingReasons() {
        val snapshot = DiagnosticsSnapshot(
                features = listOf(health("a", HealthState.PARTIAL, error = "安装失败", failures = 2)
                        .copy(hits = 9, procs = listOf("main"))),
                blocked = mapOf("a" to "依赖未就绪", "unknown" to "接口不可用")
        )
        val details = diagnosticsFeatureDetails(snapshot)
        assertEquals(listOf("功能a", "unknown"), details.map { it.title })
        assertTrue(details[0].summary.contains("命中 9 次"))
        assertTrue(details[0].summary.contains("历史失败 2 次"))
        assertTrue(details[0].summary.contains("安装失败"))
        assertTrue(details[0].summary.contains("依赖未就绪"))
        assertTrue(details[0].summary.contains("main"))
        assertEquals("缺少：接口不可用", details[1].summary)
        assertTrue(details[0].attention)
        assertTrue(details[1].attention)
    }

    @Test fun parseCostKeepsItsUnitAndSlowFrames() {
        assertEquals("未记录", parseCostText(0L, 0))
        assertEquals("420 毫秒", parseCostText(420L, 0))
        assertEquals("1.5 秒", parseCostText(1_500L, 0))
        assertEquals("1.2 秒 · 卡顿 3 帧", parseCostText(1_240L, 3))
    }

    @Test fun healthyFeatureIsNotMarkedAsAttention() {
        val details = diagnosticsFeatureDetails(DiagnosticsSnapshot(
                features = listOf(health("a", HealthState.TRIGGERED))
        ))
        assertFalse(details.single().attention)
    }

    @Test fun problemsUseRuntimeFeaturesAndExcludeOptionalInterfaces() {
        val snapshot = DiagnosticsSnapshot(
                version = "8.0.80",
                features = listOf(health("a", HealthState.ERROR, "安装失败"))
        )
        val diagnostic = AdaptationDiagnostic(
                report = "",
                facts = AdaptationFacts(
                        listOf(AdaptationFacts.Row("功能安装", "已装 1 / 降级 0 / 关闭 0 / 失败 1"))
                ),
                issues = listOf(
                        AdaptationIssue("t2", "缺失", "无对应目标", expected = true, name = "可选接口"),
                        AdaptationIssue("t1", "缺失", "候选未命中", name = "消息接口")
                )
        )
        val problems = diagnosticsProblems(snapshot, diagnostic)
        assertEquals(listOf("功能a"), problems.map { it.title })
        assertEquals(DiagnosticsIssueKind.FEATURE, problems[0].kind)
        assertEquals("异常；安装失败", problems[0].detail)
        assertEquals("已装 1 / 降级 0 / 关闭 0 / 失败 1", diagnosticsInstallSummary(diagnostic))
    }

    @Test fun currentEnvironmentFailureOverridesOldHealthyRecord() {
        val diagnostic = AdaptationDiagnostic(
                report = "",
                facts = AdaptationFacts.EMPTY,
                issues = listOf(
                        AdaptationIssue("environment_1", "缺失", "初始化中断", name = "适配环境"),
                        AdaptationIssue("t1", "缺失", "候选未命中", name = "消息接口")
                )
        )
        val problems = diagnosticsProblems(DiagnosticsSnapshot(
                version = "8.0.80",
                features = listOf(health("a", HealthState.READY))
        ), diagnostic)
        assertEquals(listOf("适配环境"), problems.map { it.title })
        assertEquals("缺失 · 初始化中断", problems.single().detail)
    }

    @Test fun parseTargetIssuesDoNotBecomeFeatureProblems() {
        val diagnostic = AdaptationDiagnostic(
                report = "",
                facts = AdaptationFacts.EMPTY,
                issues = listOf(
                        AdaptationIssue("t1", "缺失", "候选未命中"),
                        AdaptationIssue("t1", "缺失", "候选未命中")
                )
        )
        assertTrue(diagnosticsProblems(null, diagnostic).isEmpty())
        assertTrue(diagnosticsProblems(DiagnosticsSnapshot(), diagnostic).isEmpty())
        assertTrue(diagnosticsProblems(null, null).isEmpty())
        assertEquals(null, diagnosticsInstallSummary(null))
        assertEquals(null, diagnosticsInstallSummary(diagnostic))
    }

    @Test fun diagnosticsTargetsSplitOnlySavedResolvedDescriptors() {
        assertEquals(
                listOf("Lx;->a()V", "Ly;->b()I"),
                diagnosticsTargets(DiagnosticsSnapshot(targets = "Lx;->a()V |  Ly;->b()I  | "))
        )
        assertTrue(diagnosticsTargets(DiagnosticsSnapshot()).isEmpty())
    }
}
