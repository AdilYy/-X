package com.x.adapt

/** 目标是从哪条路径定位到的。 */
enum class ResolutionSource(private val text: String) {

    /** 结构/字符串锚点自动定位。 */
    AUTO("自动"),

    /** 声明类由上游目标给出，成员按形状现场推导。 */
    DERIVED("推导"),

    /** 没有定位到。 */
    NONE("无");

    /** 来源名称。 */
    fun label(): String = text

    companion object {
        /** 由定位器 id 判断来源。 */
        fun of(locatorId: String?): ResolutionSource = when {
            locatorId.isNullOrBlank() -> NONE
            locatorId.startsWith("dex.") -> AUTO
            locatorId.startsWith("derived.") || locatorId == "reflection.graph" -> DERIVED
            else -> NONE
        }
    }
}
