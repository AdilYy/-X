package com.x.diagnostics

/** 一次适配解析拿结论的途径，页面据此判断缓存是否还有效。 */
enum class AdaptSource(private val code: String, private val text: String) {
    /** 没记录过，或者该宿主不使用锚点解析。 */
    NONE("", "暂无记录"),

    /** 本轮结论来自已有缓存，没有重新扫描。 */
    CACHE("cache", "来自缓存"),

    /** 本轮重新扫描了目标。 */
    SCAN("scan", "本次扫描"),

    /** 本轮跳过扫描，只使用已有缓存。 */
    DEGRADED("degraded", "跳过扫描");

    /** 状态名称。 */
    fun label(): String = text

    /** 存盘用的编码。 */
    fun value(): String = code

    companion object {
        /** 从配置值解析来源。 */
        fun from(value: String?): AdaptSource =
                values().firstOrNull { it.code == (value ?: "") } ?: NONE
    }
}
