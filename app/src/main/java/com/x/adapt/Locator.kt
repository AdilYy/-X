package com.x.adapt

/** 目标定位器：一种找法。同一目标可挂多个，按注册顺序执行，先出唯一结果者生效。 */
interface Locator<T> {

    /** 例如 reflection.name / dex.strings。 */
    val id: String

    /** 找候选，命中与否由注册表判定。 */
    fun find(context: ResolveContext): List<Candidate<T>>

    /** 定位器写死的宿主名（类名、方法名、字段名）。 */
    val literals: List<String>
        get() = emptyList()
}

/** 结构校验，定位器给出候选后逐项过滤。 */
fun interface Validator<T> {

    fun test(member: T): Boolean

    companion object {
        /** 不做额外校验。 */
        fun <T : Any> always(): Validator<T> = Validator { true }
    }
}
