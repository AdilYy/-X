package com.x.adapt.wechat

import com.x.adapt.AdaptRequest
import com.x.adapt.ResolveContext
import com.x.adapt.Resolution
import com.x.adapt.RuleTargetSpecs
import com.x.adapt.TargetFallback
import com.x.adapt.TargetRegistry
import com.x.compat.CompatibilityStatus
import com.x.compat.CompatibilityResolver
import com.x.compat.HostAdapter
import com.x.core.XLog
import com.x.dex.AnchorResolver
import com.x.host.HostVersion

/** 微信宿主适配入口。 */
object WeChatTargets : HostAdapter {

    private const val TAG = "X/Adapt"

    override val hostId: String = "wechat"

    /** 最近一次解析结果；解析完成前不给出结论。 */
    @Volatile
    private var lastStatus: CompatibilityStatus = CompatibilityStatus.UNVERIFIED

    override fun appliesTo(version: HostVersion): Boolean = version.isKnown

    override fun statusFor(version: HostVersion): CompatibilityStatus {
        if (!version.isKnown) return CompatibilityStatus.UNVERIFIED
        return lastStatus
    }

    override fun open(request: AdaptRequest): Resolution {
        val registry = RuleTargetSpecs.registry(request.ruleSet)
        val fallback = fallbackOf(request, registry)
        if (!request.version.isKnown) {
            return Resolution.failure(this, listOf("宿主版本未知"), fallback = fallback)
        }
        var resolver: AnchorResolver? = null
        try {
            if (registry.specifications().isEmpty()) {
                lastStatus = CompatibilityStatus.UNSUPPORTED
                return Resolution.failure(this, listOf("规则集为空"))
            }
            resolver = if (request.enabled) runCatching { request.dex() }.getOrNull() else null
            val result = registry.resolve(
                    ResolveContext(request.loader, resolver, request.onProgress), request.targetIds
            )
            if (request.targetIds == null) {
                WeChatSymbols.reportMissing(request.loader, result.report)
                WeChatSymbols.coverageGap(request.version.versionCode)?.let {
                    result.report.optionalMissing("wechat_symbols", request.version.versionName, it)
                    XLog.w(TAG, it)
                }
            }
            lastStatus = CompatibilityResolver.runtimeStatus(request.version, request.ruleSet, result.report)
            XLog.i(
                    TAG,
                    "微信目标: 命中=${result.targets().count { it.value.isResolved }} " +
                            "报告=${result.report.summary()}"
            )
            return Resolution.success(this, result, fallback)
        } catch (t: Throwable) {
            lastStatus = CompatibilityStatus.UNSUPPORTED
            return Resolution.failure(
                    this,
                    listOf("目标解析异常: ${t.javaClass.simpleName} ${t.message}"),
                    fallback = fallback
            )
        } finally {
            try { resolver?.close() } catch (_: Throwable) { }
        }
    }

    /** 单项补解析共用的一轮会话：同一适配范围内只建一次会话、读一次缓存快照。 */
    private class FallbackSession(
            val scope: String?,
            val registry: TargetRegistry,
            val resolver: AnchorResolver?,
            val session: TargetRegistry.Session
    )

    private val fallbackLock = Any()

    @Volatile
    private var fallbackSession: FallbackSession? = null

    private fun sessionOf(request: AdaptRequest, registry: TargetRegistry): FallbackSession? =
            synchronized(fallbackLock) {
                fallbackSession?.let { if (it.scope == request.scope && it.registry === registry) return it }
                if (!request.enabled) return null
                val resolver = runCatching { request.dex() }.getOrNull() ?: return null
                try { fallbackSession?.resolver?.close() } catch (_: Throwable) { }
                FallbackSession(
                        request.scope,
                        registry,
                        resolver,
                        registry.session(ResolveContext(request.loader, resolver))
                ).also { fallbackSession = it }
            }

    /** 单项补解析：复用同一会话，只查缺少的那一个目标。 */
    private fun fallbackOf(request: AdaptRequest, registry: TargetRegistry): TargetFallback = TargetFallback { id ->
        if (!registry.contains(id) || request.targetIds?.let { id !in it } == true) {
            // 规则表里没有这个目标：不是解析失败，别为它打开一次 DEX。
            XLog.d(TAG, "目标补解析跳过 $id：规则未登记")
            return@TargetFallback emptyList()
        }
        synchronized(fallbackLock) {
            val shared = sessionOf(request, registry)
            if (shared == null) {
                XLog.w(TAG, "目标补解析未命中 $id：解析引擎不可用")
                return@TargetFallback emptyList()
            }
            try {
                val target = shared.session.resolve(id)
                if (target?.isResolved == true) {
                    XLog.d(TAG, "目标补解析命中 $id: ${target.descriptor}")
                    members(target.value)
                } else {
                    XLog.w(TAG, "目标补解析未命中 $id: ${target?.descriptor ?: id}")
                    emptyList()
                }
            } catch (t: Throwable) {
                XLog.w(TAG, "目标补解析失败 $id: ${t.message}")
                emptyList()
            } finally {
                shared.resolver?.commit()
            }
        }
    }

    private fun members(value: Any?): List<Any> = when (value) {
        null -> emptyList()
        is List<*> -> value.filterNotNull()
        else -> listOf(value)
    }
}
