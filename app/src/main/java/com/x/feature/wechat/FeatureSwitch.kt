package com.x.feature.wechat

import com.x.config.ConfigSource
import com.x.config.XConfig

/** 功能开关。 */
object FeatureSwitch {

    /** 总开关与功能开关同时开启。 */
    fun on(config: ConfigSource, key: String, default: Boolean): Boolean =
            config.getBoolean(XConfig.KEY_ENABLED, XConfig.DEFAULT_ENABLED) &&
                    config.getBoolean(key, default)
}
