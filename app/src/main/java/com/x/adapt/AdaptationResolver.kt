package com.x.adapt

import android.app.Application
import com.x.dex.AnchorParseStats
import com.x.dex.DexCachePool
import com.x.dex.DexKitAnchorResolver
import com.x.dex.DexCacheScope
import com.x.dex.LoadedDexInputs
import com.x.host.HostProfile
import com.x.host.HostVersion
import com.x.rule.RuleSet

/** 适配解析的统一入口。 */
object AdaptationResolver {
    /** 解析当前宿主的全部目标。 */
    @Synchronized
    internal fun resolve(
            application: Application,
            profile: HostProfile,
            ruleSet: RuleSet,
            version: HostVersion,
            moduleApk: String?,
            scope: String,
            enabled: Boolean,
            cachePool: DexCachePool?,
            force: Boolean = false,
            onProgress: ((done: Int, total: Int, id: String, label: String) -> Unit)? = null,
            /** 非空时本轮只读缓存，不打开索引扫描。 */
            scanVeto: String? = null,
            targetIds: Set<String>? = null,
            onIndexing: ((ready: Boolean) -> Unit)? = null,
            inputs: LoadedDexInputs = LoadedDexInputs.capture(application.classLoader),
            isCurrent: () -> Boolean = {
                inputs.fingerprint() == LoadedDexInputs.capture(application.classLoader).fingerprint()
            }
    ): Resolution {
        val adapter = HostAdapters.of(profile)
                ?: return Resolution.failure(null, listOf("未登记的宿主: ${profile.id}"))
        AnchorParseStats.begin()
        DexKitAnchorResolver.resetCost()
        val currentScope = DexCacheScope.withLoadedDex(scope, inputs.fingerprint())
        val cache = if (enabled && profile.usesDexEngine) {
            // 降级时只认已经存在的桶：新建桶会淘汰别的进程正在写的缓存。
            if (scanVeto != null) cachePool?.openExisting(currentScope) else cachePool?.open(currentScope, force)
        } else {
            null
        }
        var fullPassResolver: DexKitAnchorResolver? = null
        val request = AdaptRequest(
                version = version,
                loader = application.classLoader,
                ruleSet = ruleSet,
                enabled = enabled,
                scope = currentScope,
                moduleApk = moduleApk,
                dex = {
                    if (!profile.usesDexEngine) {
                        null
                    } else {
                        val previous = fullPassResolver
                        DexKitAnchorResolver(
                                application, moduleApk, version.apkPath, cache, force && previous == null,
                                scanVeto ?: when {
                                    previous?.engineUnavailable == true -> "本轮解析引擎不可用"
                                    previous != null -> "启动补解析仅核对已有缓存"
                                    else -> null
                                },
                                expectedDexFingerprint = inputs.fingerprint(),
                                onIndexing = onIndexing,
                                rules = ruleSet.rules.filter { targetIds == null || it.id in targetIds },
                                inputs = inputs
                        ).also { if (fullPassResolver == null) fullPassResolver = it }
                    }
                },
                onProgress = onProgress,
                targetIds = targetIds
        )
        val resolution = adapter.open(request)
        if (!isCurrent()) {
            val reason = "宿主 dex 在解析期间发生变化，本轮结果已作废，请重新检查适配"
            AnchorParseStats.noteIssue(reason)
            val report = TargetReport()
            resolution.report.entries().forEach { report.blocked(it.id, reason, it.label) }
            return Resolution.failure(adapter, listOf(reason), report)
        }
        for (id in ruleSet.conflictIds) {
            if (targetIds == null || id in targetIds) {
                resolution.report.blocked(id, "当前版本存在同优先级的规则冲突，未选择目标", "")
            }
        }
        if (targetIds == null && resolution.isSuccess && fullPassResolver?.canMarkReady == true) {
            if (cache?.markReady() == false) AnchorParseStats.noteIssue("缓存未保存，稍后可重新检查")
        }
        return resolution
    }
}
