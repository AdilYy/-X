package com.x.feature.wechat

import com.x.core.Reflect
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureSpec
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/** 公众号正文与信息流的标准广告响应处理。 */
class OfficialAccountAdsFeature(private val article: Boolean) : Feature {
    override val spec = if (article) WeChatFeatures.ARTICLE_ADS else WeChatFeatures.OFFICIAL_FEED_ADS

    override fun install(context: FeatureContext) {
        context.hooks.shared("wechat.official_ads") { hooks ->
            installShared(context.withHooks(hooks))
        }
    }

    private fun installShared(context: FeatureContext) {
        val dispatch = checkNotNull(context.target("net_scene_dispatch"))
        check(dispatch.parameterCount == 3)
        val callback = dispatch.parameterTypes[2]
        check(callback.isInterface && callback.methods.any { it.name == "onGYNetEnd" && it.parameterCount == 6 })
        context.hooks.hook(dispatch, XposedInterface.Hooker { chain ->
            val arguments = chain.args
            val request = arguments.getOrNull(1)
            val original = arguments.getOrNull(2)
            if (request == null || original == null) return@Hooker chain.proceed()
            val articleEnabled = enabled(context, WeChatFeatures.ARTICLE_ADS)
            val feedEnabled = enabled(context, WeChatFeatures.OFFICIAL_FEED_ADS)
            if (!articleEnabled && !feedEnabled) return@Hooker chain.proceed()
            val endpoint = runCatching {
                val uri = Reflect.methodUp(request.javaClass, "getUri")?.invoke(request) as? String ?: ""
                val type = Reflect.methodUp(request.javaClass, "getType")?.invoke(request) as? Int ?: -1
                uri to type
            }.getOrNull() ?: return@Hooker chain.proceed()
            val feature = route(endpoint.first, endpoint.second, articleEnabled, feedEnabled)
                    ?: return@Hooker chain.proceed()
            val proxy = Proxy.newProxyInstance(callback.classLoader, arrayOf(callback)) { self, method, args ->
                when {
                    method.name == "equals" && method.parameterCount == 1 -> self === args?.getOrNull(0)
                    method.name == "hashCode" && method.parameterCount == 0 -> System.identityHashCode(self)
                    method.name == "toString" && method.parameterCount == 0 -> "X ad response callback"
                    else -> {
                        if (method.name == "onGYNetEnd" && method.parameterCount == 6 && enabled(context, feature)) {
                            val response = args?.getOrNull(4) ?: request
                            edit(response, feature)
                        }
                        try { method.invoke(original, *(args ?: emptyArray())) }
                        catch (error: InvocationTargetException) { throw error.targetException }
                    }
                }
            }
            val changed = arguments.toTypedArray()
            changed[2] = proxy
            chain.proceed(changed)
        }, "x.official_ads.response")
    }

    private fun enabled(context: FeatureContext, feature: FeatureSpec): Boolean =
            FeatureSwitch.on(context.config, feature.configKey, false)

    private fun edit(response: Any, feature: FeatureSpec) {
        try {
            HostProtoAccess.editResponse(response) { bytes ->
                val result = AdWireMessage.clean(bytes, feature.id == WeChatFeatures.ARTICLE_ADS.id)
                result.bytes.takeIf { result.changed > 0 }
            }
        } catch (_: Exception) {
        }
    }

    internal companion object {
        private val feedUris = setOf(
                "/cgi-bin/mmbiz-bin/timeline/bizmsgresortv2",
                "/cgi-bin/mmbiz-bin/timeline/getrecommendfeedsv2",
                "/cgi-bin/mmbiz-bin/batchgetmsglist"
        )
        fun accepts(article: Boolean, uri: String, type: Int): Boolean =
                if (article) type == 21909 else uri in feedUris

        fun route(uri: String, type: Int, articleEnabled: Boolean, feedEnabled: Boolean): FeatureSpec? = when {
            articleEnabled && accepts(true, uri, type) -> WeChatFeatures.ARTICLE_ADS
            feedEnabled && accepts(false, uri, type) -> WeChatFeatures.OFFICIAL_FEED_ADS
            else -> null
        }
    }
}
