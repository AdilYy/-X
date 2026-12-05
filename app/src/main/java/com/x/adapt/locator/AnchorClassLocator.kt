package com.x.adapt.locator

import com.x.adapt.Candidate
import com.x.adapt.Locator
import com.x.adapt.ResolveContext
import com.x.adapt.ResolutionSource
import com.x.core.XLog
import com.x.dex.AnchorResolver
import com.x.dex.DexResolveMismatchException
import com.x.rule.AnchorRule

/** 按类内字符串与方法形状定位类。 */
class AnchorClassLocator(private val rule: AnchorRule) : Locator<Class<*>> {

    override val id: String = "dex.class"

    override fun find(context: ResolveContext): List<Candidate<Class<*>>> {
        val resolver = context.host as? AnchorResolver ?: return emptyList()
        val hits = try {
            resolver.resolveClass(rule, context.loader)
        } catch (t: DexResolveMismatchException) {
            XLog.w(TAG, "类锚点反解失配，改用写死名 ${rule.id}: ${t.signature}")
            null
        } catch (t: Throwable) {
            XLog.w(TAG, "类锚点查询失败 ${rule.id}: ${t.message}")
            null
        }
        return listOfNotNull(hits).map {
            Candidate.of(it, 90.0, id, ResolutionSource.AUTO, it.name)
        }
    }

    private companion object {
        const val TAG = "X/Adapt"
    }
}
