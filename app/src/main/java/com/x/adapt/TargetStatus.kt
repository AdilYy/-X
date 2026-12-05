package com.x.adapt

/** 单个目标的解析状态。 */
enum class TargetStatus(private val text: String) {

    /** 定位到并通过探针。 */
    RESOLVED("命中"),

    /** 可选目标缺失，不阻断依赖它的功能。 */
    OPTIONAL_MISSING("可选缺失"),

    /** 必需目标缺失。 */
    MISSING("缺失"),

    /** 多个候选分不出主次，不猜。 */
    AMBIGUOUS("歧义"),

    /** 依赖未定位或成员不可用。 */
    BLOCKED("阻塞");

    /** 状态名称。 */
    fun label(): String = text
}
