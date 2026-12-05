package com.x.adapt

import com.x.adapt.locator.AnchorClassLocator
import com.x.adapt.locator.AnchorMethodLocator
import com.x.adapt.locator.DerivedLocator
import com.x.rule.AnchorRule
import com.x.rule.RuleSet
import java.lang.reflect.Method

/** 把规则集翻译成目标定义：一条规则一个目标，目标只在运行时按锚点定位。 */
object RuleTargetSpecs {

    private const val KIND_CLASS = "class"

    /** 构建注册表；[requiredIds] 里的目标缺失时阻断功能，其余只降级。 */
    fun registry(ruleSet: RuleSet, requiredIds: Set<String> = emptySet()): TargetRegistry {
        val registry = TargetRegistry()
        for (rules in order(group(ruleSet.rules))) {
            val required = rules.first().id in requiredIds
            if (rules.first().kind == KIND_CLASS) {
                registerClass(registry, rules, required)
            } else {
                registerMethod(registry, rules, required)
            }
        }
        return registry
    }

    /**
     * 派生目标要排在上游之后解析：注册表按顺序解析并只登记已解析结果，
     * 上游没先落地时派生定位器只能空手而归。
     */
    private fun order(groups: LinkedHashMap<String, List<AnchorRule>>): List<List<AnchorRule>> {
        val ordered = ArrayList<List<AnchorRule>>(groups.size)
        val done = LinkedHashSet<String>()
        fun visit(id: String, path: MutableList<String>) {
            if (id in done || id in path) return
            val rules = groups[id]
            if (rules == null) {
                done.add(id)
                return
            }
            path.add(id)
            val upstream = rules.firstNotNullOfOrNull { it.derive?.from }
            if (upstream != null) visit(upstream, path)
            path.removeAt(path.size - 1)
            done.add(id)
            ordered.add(rules)
        }
        groups.keys.forEach { visit(it, ArrayList()) }
        return ordered
    }

    /** 同一 id 的多条规则是不同版本或不同证据下的候选锚点，合并成一个目标依次尝试。 */
    private fun group(rules: List<AnchorRule>): LinkedHashMap<String, List<AnchorRule>> {
        val byId = LinkedHashMap<String, MutableList<AnchorRule>>()
        for (rule in rules) {
            if (rule.id.isBlank() || !hasAnchor(rule)) continue
            byId.getOrPut(rule.id) { mutableListOf() }.add(rule)
        }
        return LinkedHashMap(byId.mapValues { it.value.toList() })
    }

    private fun registerMethod(registry: TargetRegistry, rules: List<AnchorRule>, required: Boolean) {
        val spec = TargetSpec.Builder<Method>(rules.first().id, TargetKind.METHOD)
                .label(rules.first().name)
                .let { builder -> if (rules.first().all) builder.many() else builder }
        val directRules = rules.filter(::hasDirectAnchor)
        // 只有派生条件的规则不该进引擎查询，否则每轮都报一次「缺少匹配条件」。
        for (rule in directRules) spec.locator(AnchorMethodLocator(rule))
        // 单项补解析也先解析纯派生目标的上游；有直接锚点时不让派生依赖阻断直接候选。
        if (directRules.isEmpty()) {
            val upstreamIds = rules.mapNotNull { it.derive?.from }.distinct()
            if (upstreamIds.isNotEmpty()) spec.dependsOn(*upstreamIds.toTypedArray())
        }
        // 派生排最后：直查给不出答案时才沿上游关系反推。
        for (rule in rules) rule.derive?.let { spec.locator(DerivedLocator(rule, it)) }
        if (!required) spec.optional()
        registry.register(spec.build())
    }

    private fun registerClass(registry: TargetRegistry, rules: List<AnchorRule>, required: Boolean) {
        val spec = TargetSpec.Builder<Class<*>>(rules.first().id, TargetKind.CLASS)
                .label(rules.first().name)
        for (rule in rules) spec.locator(AnchorClassLocator(rule))
        if (!required) spec.optional()
        registry.register(spec.build())
    }

    /** 方法名是精确条件，与字符串锚点同样能独立定位；完整形状也能独立成立。 */
    private fun hasDirectAnchor(rule: AnchorRule): Boolean =
            rule.strings.isNotEmpty() || rule.classStrings.isNotEmpty() ||
                    rule.invokes.isNotEmpty() || rule.usingFields.isNotEmpty() ||
                    rule.anyOf.isNotEmpty() || rule.methodName != null ||
                    rule.methodShape?.isEmpty() == false || rule.classShape?.isEmpty() == false

    /** 派生条件借用上游现场，不需要引擎直查，但同样是一个能成立的目标。 */
    private fun hasAnchor(rule: AnchorRule): Boolean = hasDirectAnchor(rule) || rule.derive != null
}
