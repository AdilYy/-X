package com.x.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.x.diagnostics.AdaptationDiagnostic
import com.x.diagnostics.DiagnosticsSnapshot

/** 复制诊断的全文：适配结论在前，启动记录与逐项明细在后。 */
internal fun diagnosticText(snapshot: DiagnosticsSnapshot?, diagnostic: AdaptationDiagnostic?): String = buildString {
    if (diagnostic != null) append(diagnostic.text())
    if (snapshot?.isPresent == true) {
        if (isNotEmpty()) append("\n\n")
        append("启动记录：\n宿主：").append(snapshot.version)
        append("\n适配状态：").append(snapshot.status.ifBlank { "暂无记录" })
        append("\n解析来源：").append(snapshot.source.label())
        append("\n接口解析：").append(snapshot.targetSummary.ifBlank { "未记录" })
        append("\n记录时间：").append(snapshot.checkedAt.ifBlank { "未记录" })
        append("\n解析耗时：").append(if (snapshot.parseCostMs > 0) "${snapshot.parseCostMs} 毫秒" else "未记录")
        if (snapshot.targetDriftDetail.isNotBlank()) append("\n目标变化：").append(snapshot.targetDriftDetail)
        if (snapshot.optionalMissing.isNotBlank()) append("\n可选缺失：").append(snapshot.optionalMissing)
        append("\n\n运行问题：")
        val issues = diagnosticsIssues(snapshot)
        if (issues.isEmpty()) append("无")
        issues.forEach { append('\n').append(it.title).append('：').append(it.detail) }
        append("\n\n功能状态：")
        diagnosticsFeatureDetails(snapshot).forEach {
            append('\n').append(it.title).append('：').append(it.summary)
        }
        append("\n\n已解析接口：")
        val targets = diagnosticsTargets(snapshot)
        if (targets.isEmpty()) append("未记录")
        targets.forEach { append('\n').append(it) }
    }
}

internal fun copyText(context: Context, label: String, text: String, success: String) {
    val copied = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null || text.isBlank()) false else {
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }
    }.getOrDefault(false)
    com.x.core.XToast.show(context, if (copied) success else "复制失败")
}

internal fun copyDiagnostic(context: Context, text: String) {
    copyText(context, "X 适配诊断", text, "诊断已复制")
}
