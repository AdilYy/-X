package com.x.feature.wechat

import com.x.config.XSettings
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import io.github.libxposed.api.XposedInterface

internal data class SourceLabel(val id: String, val name: String) {
    val encoded get() = "$id|$name"
    companion object {
        val presets: List<SourceLabel> = SourceLabelDefaults.items.map { SourceLabel(it.first, it.second) }
        private val appId = Regex("w[xw][0-9a-fA-F]{16}")
        fun parse(value: String): SourceLabel? {
            val id = value.substringBefore('|').trim()
            val name = value.substringAfter('|', "").trim()
            if (!appId.matches(id) || name.length !in 1..64 || name.any { it.isISOControl() }) return null
            return SourceLabel(id, name)
        }
    }
}

internal class MomentsSourceFeature : Feature {
    override val spec = WeChatFeatures.MOMENTS_SOURCE

    private fun setting(context: FeatureContext): SourceLabel? {
        if (!FeatureSwitch.on(context.config, spec.configKey, false)) return null
        return SourceLabel.parse(context.config.getString(XSettings.KEY_MOMENTS_SOURCE_LABEL, ""))
    }

    override fun install(context: FeatureContext) {
        val commit = requireNotNull(context.target("source_commit"))
        val id = requireNotNull(context.target("source_sdk_id"))
        val name = requireNotNull(context.target("source_sdk_name"))
        require(listOf(id, name).all { it.declaringClass == commit.declaringClass &&
                it.returnType == commit.declaringClass && !Reflect.isStatic(it) })
        context.hooks.hook(commit, XposedInterface.Hooker { chain ->
            val value = setting(context)
            if (value != null) runCatching {
                id.invoke(chain.getThisObject(), value.id)
                name.invoke(chain.getThisObject(), value.name)
                XDiagnostics.hit(context.diagnostics, spec.id)
            }.onFailure { XLog.w("X/Source", "朋友圈来源设置失败：${XLog.errorType(it)}") }
            chain.proceed()
        }, "x.source.moments")
    }
}
