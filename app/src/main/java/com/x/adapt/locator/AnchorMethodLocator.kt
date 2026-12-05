package com.x.adapt.locator

import com.x.adapt.Candidate
import com.x.adapt.Locator
import com.x.adapt.ResolveContext
import com.x.adapt.ResolvedTarget
import com.x.adapt.ResolutionSource
import com.x.core.XLog
import com.x.dex.AnchorResolver
import com.x.dex.DexResolveMismatchException
import com.x.rule.AnchorRule
import java.lang.reflect.Method

/** 按规则里的字符串、调用或方法名锚点定位，交给运行时反解。 */
class AnchorMethodLocator(private val rule: AnchorRule) : Locator<Method> {

    override val id: String = "dex.anchor"

    override fun find(context: ResolveContext): List<Candidate<Method>> {
        val resolver = context.host as? AnchorResolver ?: return emptyList()
        val hits = try {
            resolver.resolveAll(rule, context.loader)
        } catch (t: DexResolveMismatchException) {
            XLog.w(TAG, "反解失配，改用运行时兜底 ${rule.id}: ${t.signature}")
            emptyList()
        } catch (t: Throwable) {
            XLog.w(TAG, "锚点查询失败 ${rule.id}: ${t.message}")
            emptyList()
        }
        return hits.map {
            Candidate.of(it, 90.0, id, ResolutionSource.AUTO, ResolvedTarget.describe(it))
        }
    }

    private companion object {
        const val TAG = "X/Adapt"
    }
}
