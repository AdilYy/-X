package com.x.adapt

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** 单个目标的最终结果：状态、来源、描述、证据以及反射取到的成员。 */
class ResolvedTarget internal constructor(
        val id: String,
        val kind: TargetKind,
        val status: TargetStatus,
        val source: ResolutionSource,
        val descriptor: String,
        val evidence: List<String>,
        val value: Any?,
        /** 首选定位器写死的宿主名。 */
        val literals: List<String>,
        /** 目标中文名。 */
        val label: String
) {

    /** 是否命中。 */
    val isResolved: Boolean
        get() = status == TargetStatus.RESOLVED

    companion object {

        /** 单值命中。 */
        internal fun resolved(spec: TargetSpec<*>, candidate: Candidate<*>): ResolvedTarget =
                ResolvedTarget(
                        spec.id, spec.kind, TargetStatus.RESOLVED, candidate.source,
                        describe(candidate.member), candidate.evidence, candidate.member,
                        spec.primaryLiterals, spec.label
                )

        /** 多值命中：全部成员一起交付，报告仍按一个目标计。 */
        internal fun resolvedMany(
                spec: TargetSpec<*>,
                candidates: List<Candidate<*>>,
                members: List<Any>
        ): ResolvedTarget {
                val evidence = candidates.map { "${it.locator} -> ${describe(it.member)}" }
                val descriptor = members.joinToString(", ", "${members.size} 个: ") { describe(it) }
                val source = candidates.firstOrNull()?.source ?: ResolutionSource.NONE
                return ResolvedTarget(
                        spec.id, spec.kind, TargetStatus.RESOLVED, source, descriptor,
                        evidence, members.toList(), spec.primaryLiterals, spec.label
                )
        }

        /** 未命中。 */
        internal fun missing(spec: TargetSpec<*>): ResolvedTarget =
                ResolvedTarget(
                        spec.id, spec.kind,
                        if (spec.required) TargetStatus.MISSING else TargetStatus.OPTIONAL_MISSING,
                        ResolutionSource.NONE, "未命中", emptyList(), null, spec.primaryLiterals,
                        spec.label
                )

        /** 候选分不出主次。 */
        internal fun ambiguous(spec: TargetSpec<*>, candidates: List<Candidate<*>>): ResolvedTarget {
                val evidence = candidates.map { "${it.locator} -> ${describe(it.member)}" }
                return ResolvedTarget(
                        spec.id, spec.kind, TargetStatus.AMBIGUOUS, ResolutionSource.NONE,
                        "候选 ${candidates.size} 个", evidence, null, spec.primaryLiterals,
                        spec.label
                )
        }

        /** 依赖未定位或成员不可用。 */
        internal fun blocked(spec: TargetSpec<*>, reason: String): ResolvedTarget =
                ResolvedTarget(
                        spec.id, spec.kind, TargetStatus.BLOCKED, ResolutionSource.NONE,
                        reason, emptyList(), null, spec.primaryLiterals, spec.label
                )

        /** 报告里用的可读描述。 */
        fun describe(member: Any?): String = when (member) {
            null -> "null"
            is Class<*> -> member.name
            is Method -> member.declaringClass.name + "#" + member.name +
                    parameters(member.parameterTypes) + ":" + member.returnType.name
            is Field -> member.declaringClass.name + "#" + member.name + ":" + member.type.name
            is Constructor<*> -> member.declaringClass.name + parameters(member.parameterTypes)
            else -> member.toString()
        }

        private fun parameters(types: Array<Class<*>>): String =
                types.joinToString(",", "(", ")") { it.name }
    }
}
