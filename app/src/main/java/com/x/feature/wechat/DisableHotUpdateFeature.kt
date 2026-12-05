package com.x.feature.wechat

import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import com.x.host.EarlyShield

private const val TAG = "X/HotUpdate"

/** 屏蔽热更新：不加载微信热更新补丁。 */
class DisableHotUpdateFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("disable_hot_update")!!

    /** 记录早期屏蔽状态。 */
    override fun install(context: FeatureContext) {
        context.markPureRegistration()
        if (!HotUpdateLogic.enabled(context.config)) return
        XLog.i(
                TAG,
                "热更新屏蔽: 早期通道=${EarlyShield.installed()} 进程=${context.processName}"
        )
        XDiagnostics.hit(context.diagnostics, spec.id)
    }
}

/** 热更新屏蔽开关。 */
object HotUpdateLogic {

    /** 是否启用屏蔽。 */
    fun enabled(config: ConfigSource): Boolean = FeatureSwitch.on(
            config,
            XConfig.KEY_DISABLE_HOT_UPDATE,
            XConfig.DEFAULT_DISABLE_HOT_UPDATE
    )
}
