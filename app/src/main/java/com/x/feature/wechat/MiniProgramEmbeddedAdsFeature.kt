package com.x.feature.wechat

import com.x.feature.Feature
import com.x.feature.FeatureContext
import io.github.libxposed.api.XposedInterface

/** 小程序嵌入广告的请求参数与广告槽响应清理。 */
class MiniProgramEmbeddedAdsFeature : Feature {
    override val spec = WeChatFeatures.MINI_PROGRAM_EMBEDDED_ADS

    override fun install(context: FeatureContext) {
        val request = checkNotNull(context.targetClass("mini_ad_request"))
        val constructors = request.declaredConstructors.filter { String::class.java in it.parameterTypes }
        check(constructors.isNotEmpty()) { "广告请求构造入口缺失" }
        for (constructor in constructors) {
            context.hooks.hook(constructor, XposedInterface.Hooker { chain ->
                if (!enabled(context)) return@Hooker chain.proceed()
                val arguments = chain.args.toTypedArray()
                for (index in arguments.indices) {
                    val text = arguments[index] as? String ?: continue
                    try {
                        val edit = AdPayloadCleaner.request(text) ?: continue
                        arguments[index] = edit.text
                    } catch (_: Exception) {
                    }
                }
                chain.proceed(arguments)
            }, "x.mini_embedded.request.${constructor.parameterCount}")
        }
        val transfer = checkNotNull(context.target("brand_ad_transfer"))
        context.hooks.hook(transfer, XposedInterface.Hooker { chain ->
            if (enabled(context)) {
                chain.args.firstOrNull()?.let { result ->
                    try {
                        HostProtoAccess.cleanTransfer(result)
                    } catch (_: Exception) {
                    }
                }
            }
            chain.proceed()
        }, "x.mini_embedded.transfer")
    }

    private fun enabled(context: FeatureContext): Boolean = FeatureSwitch.on(context.config, spec.configKey, false)
}
