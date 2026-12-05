package com.x.feature.wechat

import android.os.Process
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec

private const val TAG = "X/Diagnostics"

/** 启动诊断：记录宿主版本、进程、框架与功能状态。 */
class HostDiagnosticsFeature(
        /** 功能元数据由宿主清单提供，默认取微信条目。 */
        override val spec: FeatureSpec = FeatureRegistry.find("host_diagnostics")!!
) : Feature {

    /** 输出启动诊断信息。 */
    override fun install(context: FeatureContext) {
        context.markPureRegistration()
        XLog.i(
                TAG,
                "宿主: ${context.hostPackage} 进程: ${context.processName} " +
                        "主进程: ${context.isMainProcess} 64 位: ${Process.is64Bit()}"
        )
        XLog.i(TAG, "宿主版本：${context.hostVersion} 框架：${context.framework}")
        XLog.i(
                TAG,
                "配置: ${context.config.origin} 锚点: ${context.targets.size} " +
                        "适配: " + (context.diagnostics?.getString(XDiagnostics.KEY_ADAPTER, "未采集") ?: "未采集")
        )
        // 摘要只统计当前宿主的功能，QQ 与微信的清单不能混在一起。
        val summary = StringBuilder()
        for (entry in FeatureRegistry.of(spec.hostId)) {
            summary.append(entry.id).append('=').append(XDiagnostics.hits(entry.id)).append(' ')
            val missing = entry.requiredTargets.filter { context.target(it) == null }
            if (missing.isNotEmpty()) {
                XLog.w(TAG, "功能 ${entry.id} 缺锚点：$missing")
            }
        }
        XLog.i(TAG, "功能命中：$summary")
        XDiagnostics.hit(context.diagnostics, spec.id)
    }
}
