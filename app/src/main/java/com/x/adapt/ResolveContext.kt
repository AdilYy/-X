package com.x.adapt

/** 一次解析的上下文：类加载器、宿主附加载荷、已解析目标。 */
class ResolveContext(
        val loader: ClassLoader,
        /**
         * 宿主附加载荷，类型由定位器与调用方约定，注册表本身不解释。
         */
        val host: Any? = null,
        /** 顶层目标的已完成计数与当前目标，供界面展示进度。 */
        val onProgress: ((done: Int, total: Int, id: String, label: String) -> Unit)? = null
) {

    private val resolved = LinkedHashMap<String, ResolvedTarget>()

    /** 取已解析目标的成员，未命中返回 null。 */
    fun value(id: String): Any? = resolved[id]?.value

    /** 登记一个解析结果，供依赖型定位器取上游。 */
    internal fun put(target: ResolvedTarget) {
        resolved[target.id] = target
    }
}
