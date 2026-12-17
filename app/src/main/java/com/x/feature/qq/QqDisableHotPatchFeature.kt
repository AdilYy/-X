package com.x.feature.qq

import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.host.EarlyShield

/** QQ 热补丁屏蔽：早期钩子在应用加载前安装，这里只核对结果。 */
class QqDisableHotPatchFeature : Feature {

    /** 功能元数据。 */
    override val spec = QqFeatures.HOT_PATCH_BLOCK

    /** 核对 RFix 早期钩子。 */
    override fun install(context: FeatureContext) {
        context.markPureRegistration()
        if (EarlyShield.rfixHooks() > 0) {
            XLog.i(TAG, "RFix 早期钩子就绪")
            return
        }
        XDiagnostics.recordFeatureIssue(
                context.diagnostics, spec.id,
                "RFix 早期钩子未安装，开启后需要重启宿主", required = false
        )
        XLog.w(TAG, "RFix 早期钩子未安装")
    }

    private companion object {
        const val TAG = "X/QqHotPatch"
    }
}
