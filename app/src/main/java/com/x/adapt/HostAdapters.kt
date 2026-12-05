package com.x.adapt

import com.x.adapt.qq.QqTargets
import com.x.adapt.wechat.WeChatTargets
import com.x.compat.HostAdapter
import com.x.host.HostProfile

/** 宿主适配表：一个宿主一个入口，解析流程共用。 */
object HostAdapters {

    private val adapters: Map<String, HostAdapter> = linkedMapOf(
            WeChatTargets.hostId to WeChatTargets,
            QqTargets.hostId to QqTargets
    )

    /** 按宿主编号取适配入口。 */
    fun of(hostId: String?): HostAdapter? = adapters[hostId]

    /** 按宿主档案取适配入口。 */
    fun of(profile: HostProfile?): HostAdapter? = of(profile?.id)

    /** 全部已登记入口。 */
    fun all(): Collection<HostAdapter> = adapters.values
}
