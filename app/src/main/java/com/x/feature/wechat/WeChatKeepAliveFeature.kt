package com.x.feature.wechat

import android.content.Context
import com.x.config.ConfigSource
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec

private const val KEEP_ALIVE_TAG = "X/KeepAliveFeature"

/** 微信强保活：按功能开关启动前台服务、WakeLock 与 Root 白名单。 */
class WeChatKeepAliveFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("wechat_keep_alive")!!

    private var app: Context? = null
    private var config: ConfigSource? = null

    /** 安装保活能力。 */
    override fun install(context: FeatureContext) {
        context.markPureRegistration()
        val hostApp = context.appContext
        if (hostApp == null) {
            XDiagnostics.recordFeatureIssue(
                    context.diagnostics, spec.id, "宿主 Application 不可用", required = true
            )
            return
        }
        app = hostApp.applicationContext ?: hostApp
        config = context.config
        KeepAliveRuntime.apply(app, context.config)
        XLog.i(KEEP_ALIVE_TAG, "强保活已应用")
    }

    /** 开关变化时同步启停。 */
    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (featureId != spec.id) return
        val current = config ?: return
        KeepAliveRuntime.apply(app, current)
    }

    /** 保活细项变化时重新应用配置。 */
    override fun onAppearanceChanged(featureId: String) {
        if (featureId != spec.id) return
        val current = config ?: return
        KeepAliveRuntime.apply(app, current)
    }
}
