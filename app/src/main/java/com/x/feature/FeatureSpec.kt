package com.x.feature

import com.x.feature.qq.QqFeatures
import com.x.feature.wechat.WeChatFeatures

/** 功能生效的宿主进程类别。 */
enum class FeatureProcess {

    /** 宿主主进程。 */
    MAIN,

    /** 小程序、沙箱一类容器进程。 */
    WEB,

    /** 其余辅助进程，例如推送与消息长连接。 */
    AUX
}

/** 功能元数据。 */
data class FeatureSpec(
        val id: String,
        val label: String,
        val summary: String,
        val defaultEnabled: Boolean,
        val requiredTargets: List<String> = emptyList(),
        /** 归属宿主编号，见 HostRegistry。 */
        val hostId: String = "wechat",
        /** 设置页分组。 */
        val group: String = "OTHER",
        /** 开关配置键，空串表示开关在别处单独渲染。 */
        val configKey: String = "",
        /** 必开项，设置页不可关闭。 */
        val locked: Boolean = false,
        /** 依赖宿主内部接口，宿主接口不可用时置灰。 */
        val requiresHostApis: Boolean = false,
        /** 生效的进程类别，默认只在宿主主进程装配。 */
        val processes: Set<FeatureProcess> = setOf(FeatureProcess.MAIN),
        /** 功能会用到的宿主接口；缺失时退回写死名，不阻断安装。 */
        val optionalTargets: List<String> = emptyList(),
        /** 首次安装可以推迟到适配复查完成。 */
        val supportsLateInstall: Boolean = false
) {
    /** 是否在设置页以开关形式出现。 */
    val toggleable: Boolean get() = configKey.isNotEmpty()
}

/** 各宿主功能清单的汇总入口。 */
object FeatureRegistry {

    /** 微信宿主编号。 */
    const val WECHAT: String = WeChatFeatures.HOST_ID

    /** QQ 宿主编号。 */
    const val QQ: String = QqFeatures.HOST_ID

    /** 已登记的全部功能。 */
    val all: List<FeatureSpec> = WeChatFeatures.all + QqFeatures.all

    /** 按宿主列出功能。 */
    fun of(hostId: String): List<FeatureSpec> = all.filter { it.hostId == hostId }

    /** 是否为 QQ 宿主。 */
    fun isQq(hostId: String): Boolean = hostId == QQ

    /** 按编号查功能。 */
    fun find(id: String): FeatureSpec? = all.firstOrNull { it.id == id }

    /**
     * 本进程会安装的功能所声明的目标。
     *
     * <p>[onlyLocked] 用于总开关关闭时，只算常驻入口要用的目标。</p>
     */
    fun scopedTargets(
            hostId: String,
            processKinds: Set<FeatureProcess>,
            onlyLocked: Boolean = false
    ): Set<String> = of(hostId).asSequence()
            .filter { !onlyLocked || it.locked }
            .filter { spec -> spec.processes.any { it in processKinds } }
            .flatMap { spec -> (spec.requiredTargets + spec.optionalTargets).asSequence() }
            .toSet()
}
