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
import com.x.host.HostVersion
import java.io.Closeable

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
        var resolver: Any? = null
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
            (resolver as? Closeable)?.let { runCatching { it.close() } }
        }
    }

    /** 单项补解析：重新建一次会话，只查这一个目标。 */
    private fun fallbackOf(request: AdaptRequest, registry: TargetRegistry): TargetFallback = TargetFallback { id ->
        if (!registry.contains(id) || request.targetIds?.let { id !in it } == true) {
            // 规则表里没有这个目标：不是解析失败，别为它打开一次 DEX。
            XLog.d(TAG, "目标补解析跳过 $id：规则未登记")
            return@TargetFallback emptyList()
        }
        var resolver: Any? = null
        try {
            resolver = if (request.enabled) runCatching { request.dex() }.getOrNull() else null
            val session = registry.session(ResolveContext(request.loader, resolver))
            val target = session.resolve(id)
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
            (resolver as? Closeable)?.let { runCatching { it.close() } }
        }
    }

    private fun members(value: Any?): List<Any> = when (value) {
        null -> emptyList()
        is List<*> -> value.filterNotNull()
        else -> listOf(value)
    }
}
