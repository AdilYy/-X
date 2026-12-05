package com.x.adapt

/**
 * 目标注册表：按依赖顺序解析，统一判定命中，并写出一份可核对的报告。
 *
 * 依赖没定位到的目标记「阻塞」不再猜；多个候选分差不足记「歧义」；
 * 可选目标缺失只降级，不阻断功能。
 */
class TargetRegistry {

    private val specs = LinkedHashMap<String, TargetSpec<*>>()

    /** 登记目标定义。 */
    fun register(spec: TargetSpec<*>): TargetRegistry {
        require(!specs.containsKey(spec.id)) { "目标重复注册: ${spec.id}" }
        specs[spec.id] = spec
        return this
    }

    /** 全部目标定义，供诊断枚举，不参与解析。 */
    fun specifications(): Collection<TargetSpec<*>> = specs.values.toList()

    /** 这个 id 有没有登记过：没有就只能跳过，不必再开一次解析会话。 */
    fun contains(id: String): Boolean = specs.containsKey(id)

    /** 按类加载器解析全部目标。 */
    fun resolve(loader: ClassLoader, host: Any? = null): Result =
            resolve(ResolveContext(loader, host))

    /** 解析全部目标。 */
    fun resolve(context: ResolveContext, targetIds: Set<String>? = null): Result {
        val session = session(context)
        val ids = specs.keys.filter { targetIds == null || it in targetIds }
        for ((index, id) in ids.withIndex()) {
            context.onProgress?.invoke(index, ids.size, id, specs[id]?.label.orEmpty())
            session.resolve(id)
            if (index == ids.lastIndex) {
                context.onProgress?.invoke(ids.size, ids.size, id, specs[id]?.label.orEmpty())
            }
        }
        return session.result()
    }

    /** 新建一次可增量解析的会话，已解析过的目标不会重复查询。 */
    fun session(context: ResolveContext): Session = Session(this, context)

    /** 解析会话：整批解析与事后单项补救共用同一份结果与报告。 */
    class Session internal constructor(
            private val registry: TargetRegistry,
            private val context: ResolveContext
    ) {

        private val results = LinkedHashMap<String, ResolvedTarget>()
        private val report = TargetReport()
        private val stack = ArrayList<String>()

        /** 解析单个目标，连同它的依赖；已解析过的直接返回。 */
        fun resolve(id: String): ResolvedTarget? =
                registry.resolveOne(id, context, results, report, stack)

        /** 转成完整结果。 */
        fun result(): Result = Result(results, report)
    }

    private fun resolveOne(
            id: String,
            context: ResolveContext,
            results: MutableMap<String, ResolvedTarget>,
            report: TargetReport,
            stack: MutableList<String>
    ): ResolvedTarget? {
        results[id]?.let { return it }
        val spec = specs[id] ?: return null
        if (stack.contains(id)) {
            return record(
                    ResolvedTarget.blocked(spec, "循环依赖: ${path(stack, id)}"),
                    context, results, report
            )
        }
        stack.add(id)
        return try {
            resolveSpec(spec, context, results, report, stack)
        } catch (t: Throwable) {
            record(
                    ResolvedTarget.blocked(spec, "目标解析异常: ${t.javaClass.simpleName} ${t.message.orEmpty()}"),
                    context, results, report
            )
        } finally {
            stack.removeAt(stack.size - 1)
        }
    }

    private fun resolveSpec(
            spec: TargetSpec<*>,
            context: ResolveContext,
            results: MutableMap<String, ResolvedTarget>,
            report: TargetReport,
            stack: MutableList<String>
    ): ResolvedTarget {
        for (dependency in spec.dependencies) {
            val upstream = resolveOne(dependency, context, results, report, stack)
            if (upstream == null || !upstream.isResolved) {
                return record(
                        ResolvedTarget.blocked(spec, "依赖未定位: $dependency"),
                        context, results, report
                )
            }
        }
        if (spec.multi) return resolveMany(spec, context, results, report)

        // 某个定位器给出多个同分候选时先记下，继续问下一个定位器；
        // 后面的定位器能给出唯一答案就用它，全都给不出才报歧义。
        var valid: List<Candidate<*>> = emptyList()
        var ambiguous: List<Candidate<*>> = emptyList()
        for (locator in spec.locators) {
            val found = locator.find(context).filter { spec.accept(it.member) }
            if (found.isEmpty()) continue
            val sorted = found.sortedByDescending { it.score }
            val top = sorted.first()
            if (sorted.size == 1 || top.score - sorted[1].score >= LEAD_THRESHOLD) {
                valid = sorted
                break
            }
            if (ambiguous.isEmpty()) ambiguous = sorted
        }
        if (valid.isEmpty()) {
            if (ambiguous.isNotEmpty()) {
                return record(ResolvedTarget.ambiguous(spec, ambiguous), context, results, report)
            }
            return record(ResolvedTarget.missing(spec), context, results, report)
        }
        val best = valid.first()
        if (best.score < RESOLVE_THRESHOLD) {
            return record(ResolvedTarget.missing(spec), context, results, report)
        }
        val rejected = TargetProbe.reject(best.member)
        if (rejected != null) {
            return record(ResolvedTarget.blocked(spec, rejected), context, results, report)
        }
        return record(ResolvedTarget.resolved(spec, best), context, results, report)
    }

    /** 多值目标：按定位器优先级取第一个能给出可用成员的查询，全部交付。 */
    private fun resolveMany(
            spec: TargetSpec<*>,
            context: ResolveContext,
            results: MutableMap<String, ResolvedTarget>,
            report: TargetReport
    ): ResolvedTarget {
        for (locator in spec.locators) {
            val found = ArrayList<Candidate<*>>()
            val usable = ArrayList<Any>()
            for (candidate in locator.find(context)) {
                val member = candidate.member
                if (!spec.accept(member)) continue
                if (TargetProbe.reject(member) != null) continue
                found.add(candidate)
                usable.add(member)
            }
            if (usable.isEmpty()) continue
            return record(ResolvedTarget.resolvedMany(spec, found, usable), context, results, report)
        }
        return record(ResolvedTarget.missing(spec), context, results, report)
    }

    private fun record(
            target: ResolvedTarget,
            context: ResolveContext,
            results: MutableMap<String, ResolvedTarget>,
            report: TargetReport
    ): ResolvedTarget {
        results[target.id] = target
        context.put(target)
        when (target.status) {
            TargetStatus.RESOLVED -> report.resolved(
                    target.id, target.source, target.descriptor, target.literals, target.label
            )

            TargetStatus.MISSING -> report.missing(target.id, target.descriptor, target.label)
            TargetStatus.OPTIONAL_MISSING ->
                report.optionalMissing(target.id, target.descriptor, target.label)

            TargetStatus.AMBIGUOUS -> report.ambiguous(target.id, target.descriptor, target.label)
            TargetStatus.BLOCKED -> report.blocked(target.id, target.descriptor, target.label)
        }
        return target
    }

    private fun path(stack: List<String>, id: String): String =
            (stack + id).joinToString(" -> ")

    /** 一次完整解析的结果。 */
    class Result internal constructor(
            private val resolved: Map<String, ResolvedTarget>,
            val report: TargetReport
    ) {

        /** 取单个目标。 */
        fun get(id: String): ResolvedTarget? = resolved[id]

        /** 取成员，未命中返回 null。 */
        fun value(id: String): Any? = resolved[id]?.value

        /** 多值目标的成员，单值目标返回单元素列表。 */
        fun values(id: String): List<Any> = when (val value = value(id)) {
            null -> emptyList()
            is List<*> -> value.filterNotNull()
            else -> listOf(value)
        }

        /** 是否命中。 */
        fun isResolved(id: String): Boolean = resolved[id]?.isResolved == true

        /** 全部目标。 */
        fun targets(): Map<String, ResolvedTarget> = resolved
    }

    private companion object {
        /** 低于这个分数的候选不算可用。 */
        const val RESOLVE_THRESHOLD = 70.0

        /** 首选候选领先不足这个分数时算歧义。 */
        const val LEAD_THRESHOLD = 20.0
    }
}
