package com.x.adapt

import com.x.dex.AnchorResolver
import com.x.host.HostVersion
import com.x.rule.RuleSet

/** 一次适配解析的入参。 */
class AdaptRequest(
        val version: HostVersion,
        val loader: ClassLoader,
        /** 当前生效的规则集，微信等规则驱动的宿主用它生成目标。 */
        val ruleSet: RuleSet = RuleSet.empty(""),
        /** 总开关关闭时不允许启动 DEX 扫描。 */
        val enabled: Boolean = true,
        /** 缓存作用域，随模块版本、宿主指纹、规则版本变化。 */
        val scope: String = "",
        val moduleApk: String? = null,
        /** 惰性创建解析引擎，调用方负责在解析后释放；同一轮适配内可复用返回的实例。 */
        val dex: () -> AnchorResolver? = { null },
        /** 逐目标解析进度，供界面展示；不需要时传 null。 */
        val onProgress: ((done: Int, total: Int, id: String, label: String) -> Unit)? = null,
        /** 本轮目标范围，null 表示解析整个注册表。 */
        val targetIds: Set<String>? = null
)
