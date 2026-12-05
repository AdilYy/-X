package com.x.adapt

/** 主解析未命中的目标，按 id 单独再解析一次。 */
fun interface TargetFallback {

    /** 取目标成员，未命中返回空列表。 */
    fun resolve(id: String): List<Any>
}
