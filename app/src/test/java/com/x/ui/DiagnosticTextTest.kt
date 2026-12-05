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

class DiagnosticTextTest {
    @Test fun absentRecordsProduceNoCopyActionContent() {
        assertEquals("", diagnosticText(null, null))
        assertEquals("", diagnosticText(DiagnosticsSnapshot(), null))
    }

    @Test fun fullReportKeepsFeatureInterfacesAndOptionalIssues() {
        val diagnostic = AdaptationDiagnostic(
                "适配检查结果",
                AdaptationFacts(listOf(AdaptationFacts.Row("功能 · 示例", "已开启；接口：示例接口 [example]"))),
                listOf(
                        AdaptationIssue("optional", "可选缺失", "未定位", true, "可选接口"),
                        AdaptationIssue("required", "阻塞", "定位异常\n候选不唯一", name = "必需接口")
                )
        )
        val text = diagnosticText(null, diagnostic)
        assertTrue(text.contains("适配检查结果"))
        assertTrue(text.contains("功能 · 示例：已开启；接口：示例接口 [example]"))
        assertTrue(text.contains("optional（可选接口）：未定位"))
        assertTrue(!text.contains("（可选）"))
        assertTrue(text.contains("required（必需接口）：定位异常\n候选不唯一"))
        assertTrue(text.indexOf("required") < text.indexOf("optional"))
    }

    @Test fun savedSnapshotCopyIncludesRuntimeFailuresAndResolvedTargets() {
        val snapshot = DiagnosticsSnapshot(
                version = "当前宿主版本",
                targets = "Lexample/Host;->call()V",
                features = listOf(FeatureHealth("example", "示例", HealthState.ERROR, 3, 4, "调用异常"))
        )
        val text = diagnosticText(snapshot, null)
        assertTrue(text.contains("宿主：当前宿主版本"))
        assertTrue(text.contains("解析耗时：未记录"))
        assertTrue(text.contains("调用异常"))
        assertTrue(text.contains("Lexample/Host;->call()V"))
        assertFalse(text.contains("解析耗时：0"))
    }

    @Test fun initializationFailureCanBeCopiedWithoutSnapshot() {
        val diagnostic = AdaptationDiagnostic("初始化未完成", AdaptationFacts.EMPTY,
                listOf(AdaptationIssue("initialization", "未完成", "引擎不可用", name = "宿主适配")))
        val text = diagnosticText(null, diagnostic)
        assertTrue(text.contains("引擎不可用"))
        assertFalse(text.contains("无适配问题"))
    }
}
