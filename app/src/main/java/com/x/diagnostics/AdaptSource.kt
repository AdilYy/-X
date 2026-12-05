package com.x.diagnostics

/** 一次适配解析拿结论的途径，页面据此判断缓存是否还有效。 */
enum class AdaptSource(private val code: String, private val text: String) {
    /** 没记录过，或者该宿主不使用锚点解析。 */
    NONE("", "未记录"),

    /** 本进程一条锚点都没解析，直接用了别的进程写好的结果。 */
    REUSE("reuse", "复用其他进程结果"),

    /** 本轮不允许扫描（等主进程超时或可用内存偏低），未命中的锚点留空。 */
    DEGRADED("degraded", "缓存降级（未扫描）"),

    /** 全部锚点都从描述符缓存还原。 */
    CACHE("cache", "缓存命中"),

    /** 一部分缓存命中，剩下的重新扫描。 */
    MIXED("mixed", "部分缓存，其余扫描"),

    /** 一条缓存都没命中，整轮重新扫描。 */
    SCAN("scan", "全量扫描");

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
