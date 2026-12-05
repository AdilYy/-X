package com.x.adapt

/** 一个定位器给出的候选目标：分数只用于同类候选排序，不参与运行逻辑。 */
class Candidate<T>(
        val member: T,
        val score: Double,
        /** 定位器 id，例如 reflection.name / dex.strings。 */
        val locator: String,
        val source: ResolutionSource,
        val evidence: List<String> = emptyList()
) {
    companion object {
        /** 构造候选。 */
        fun <T> of(
                member: T,
                score: Double,
                locator: String,
                source: ResolutionSource,
                vararg evidence: String
        ): Candidate<T> = Candidate(member, score, locator, source, evidence.toList())
    }
}
