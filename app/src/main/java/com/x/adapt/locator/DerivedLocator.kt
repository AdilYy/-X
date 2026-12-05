package com.x.adapt.locator

import com.x.adapt.Candidate
import com.x.adapt.Locator
import com.x.adapt.ResolveContext
import com.x.adapt.ResolutionSource
import com.x.adapt.ResolvedTarget
import com.x.core.MethodDescriptor
import com.x.core.XLog
import com.x.dex.AnchorResolver
import com.x.rule.AnchorRule
import com.x.rule.DeriveSpec
import com.x.rule.MatchPattern
import com.x.rule.MethodRef
import com.x.rule.MethodShape
import com.x.rule.ParamShape
import com.x.rule.ParameterShape
import java.lang.reflect.Method

/**
 * 派生定位：规则里不写混淆名，改为从已解析的上游目标现场取。
 *
 * 上游（例如平板判定、MsgInfo 的取用入口）先按语义串定位，本目标再沿调用关系
 * 或参数类型反推，宿主改混淆名后不必改规则。
 */
class DerivedLocator(
        private val rule: AnchorRule,
        private val derive: DeriveSpec
) : Locator<Method> {

    override val id: String = "derived.${derive.use}"

    override fun find(context: ResolveContext): List<Candidate<Method>> {
        val resolver = context.host as? AnchorResolver ?: return emptyList()
        val upstream = context.value(derive.from) as? Method
        if (upstream == null) {
            XLog.d(TAG, "派生跳过 ${rule.id}：上游 ${derive.from} 未解析")
            return emptyList()
        }
        val derived = deriveRule(rule, derive, upstream)
        val hits = try {
            resolver.resolveAll(derived, context.loader)
        } catch (t: Throwable) {
            XLog.w(TAG, "派生查询失败 ${rule.id}: ${t.message}")
            return emptyList()
        }
        if (hits.isEmpty()) {
            XLog.d(TAG, "派生未命中 ${rule.id} <- ${derive.from}")
            return emptyList()
        }
        XLog.i(TAG, "派生命中 ${rule.id} <- ${derive.from}: ${hits.size} 个候选")
        return hits.map {
            Candidate.of(it, SCORE, id, ResolutionSource.DERIVED, ResolvedTarget.describe(it))
        }
    }

    /** 按上游成员重建一条只含派生证据的规则，原有混淆名条件全部丢弃。 */
    private fun deriveRule(base: AnchorRule, spec: DeriveSpec, upstream: Method): AnchorRule {
        val upstreamDescriptor = MethodDescriptor.of(upstream)
        val shape = when (spec.use) {
            USE_INVOKE -> MethodShape(
                    invokes = listOf(MethodRef(descriptor = upstreamDescriptor))
            )
            USE_PARAM_RETURN -> MethodShape(
                    params = ParamShape(
                            count = (base.paramCount ?: 1).let { it..it },
                            positional = listOf(
                                    ParameterShape(type = MatchPattern(dotName(upstream.returnType)))
                            )
                    )
            )
            USE_INVOKE_RETURN -> MethodShape(
                    invokes = listOf(
                            MethodRef(
                                    declaredClass = MatchPattern(dotName(upstream.returnType)),
                                    paramCount = spec.invokeParamCount,
                                    returnType = spec.invokeReturnType?.let { MatchPattern(it) }
                            )
                    )
            )
            else -> return base
        }
        return base.copy(
                id = "${base.id}#d${upstreamDescriptor.hashCode()}",
                strings = emptyList(),
                exactStrings = false,
                classStrings = emptyList(),
                invokes = emptyList(),
                usingFields = emptyList(),
                anyOf = emptyList(),
                noneOf = emptyList(),
                methodName = null,
                paramTypes = null,
                packagePrefix = null,
                methodShape = shape,
                classShape = null,
                paramCount = spec.paramCount ?: base.paramCount,
                returnType = spec.returnType ?: base.returnType,
                minVersionCode = null,
                maxVersionCode = null
        )
    }

    private fun dotName(type: Class<*>): String = type.name.replace('$', '.')

    private companion object {
        const val TAG = "X/Adapt"

        /** 派生结果的分数：低于锚点直查，只在直查给不出答案时生效。 */
        const val SCORE = 85.0

        const val USE_INVOKE = "invoke"
        const val USE_PARAM_RETURN = "paramReturnType"
        const val USE_INVOKE_RETURN = "invokeReturnType"
    }
}
