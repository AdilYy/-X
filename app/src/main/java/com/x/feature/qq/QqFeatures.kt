package com.x.feature.qq

import com.x.adapt.qq.QqTargets
import com.x.feature.FeatureSpec

/** QQ 宿主功能清单。 */
object QqFeatures {

    /** QQ 宿主编号。 */
    const val HOST_ID: String = "qq"

    /** 启动诊断。 */
    val HOST_DIAGNOSTICS = FeatureSpec(
            id = "qq_host_diagnostics",
            label = "启动诊断",
            summary = "记录启动和功能状态，供排查使用",
            defaultEnabled = true,
            hostId = HOST_ID,
            group = "OTHER",
            locked = true
    )

    /** 防撤回。 */
    val ANTI_RECALL = FeatureSpec(
            id = "qq_anti_recall",
            label = "防撤回",
            summary = "保留对方撤回消息并显示提示",
            defaultEnabled = false,
            hostId = HOST_ID,
            group = "CHAT",
            configKey = "anti_revoke",
            requiresHostApis = true,
            requiredTargets = listOf(
                    QqTargets.LIST_UPDATE,
                    QqTargets.LIST_ADD,
                    QqTargets.CHAT_ITEM_BIND
            ),
            optionalTargets = listOf(
                    QqTargets.INIT_SERVICE,
                    QqTargets.PUSH
            )
    )

    /** 消息时间。 */
    val MESSAGE_TIME = FeatureSpec(
            supportsLateInstall = true,
            id = "qq_message_time",
            label = "消息时间",
            summary = "自定义时间随头像上下方显示",
            defaultEnabled = false,
            hostId = HOST_ID,
            group = "CHAT",
            configKey = "feature_message_time_enabled",
            requiredTargets = listOf(QqTargets.CHAT_ITEM_BIND)
    )

    /** 长按复读。 */
    val REPEAT = FeatureSpec(
            id = "qq_repeat",
            label = "长按复读",
            summary = "长按消息再次发送",
            defaultEnabled = false,
            hostId = HOST_ID,
            group = "CHAT",
            configKey = "feature_repeat_message_enabled",
            requiredTargets = listOf(QqTargets.MENU_ROWS)
    )

    /** 启动闪屏广告。 */
    val SPLASH_AD = FeatureSpec(
            id = "qq_splash_ad",
            label = "去广告与弹窗",
            summary = "隐藏广告条、闪屏广告与互动弹窗",
            defaultEnabled = false,
            hostId = HOST_ID,
            group = "ADS",
            configKey = "feature_qq_splash_ad_removed"
    )

    /** 屏蔽热补丁。 */
    val HOT_PATCH_BLOCK = FeatureSpec(
            id = "qq_disable_hot_patch",
            label = "屏蔽热补丁",
            summary = "阻止 QQ 启动时加载 RFix 热补丁",
            defaultEnabled = false,
            hostId = HOST_ID,
            group = "OTHER",
            configKey = "feature_qq_disable_hot_patch_enabled"
    )

    /** 设置页入口。 */
    val SETTINGS_ENTRY = FeatureSpec(
            id = "qq_settings_entry",
            label = "设置页入口",
            summary = "在 QQ 设置页添加模块入口",
            defaultEnabled = true,
            hostId = HOST_ID,
            group = "OTHER",
            configKey = "feature_settings_entry_enabled",
            locked = true
    )

    /** 全部功能。 */
    val all: List<FeatureSpec> =
            listOf(HOST_DIAGNOSTICS, ANTI_RECALL, MESSAGE_TIME, REPEAT, SPLASH_AD, HOT_PATCH_BLOCK,
                    SETTINGS_ENTRY)

    init {
        check(all.size == all.map { it.id }.toSet().size) { "QQ 功能编号重复" }
        all.forEach { check(it.hostId == HOST_ID) { "QQ 功能宿主不符: ${it.id}" } }
    }
}
