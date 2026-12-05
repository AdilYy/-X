package com.x.feature.wechat

import com.x.config.ConfigSource

/** 测试用的内存配置：按 key 取值，没给的键走默认值。 */
internal class FakeConfig(private val values: Map<String, Any> = emptyMap()) : ConfigSource {

    override val origin: String = "test"

    override fun getBoolean(key: String, default: Boolean): Boolean =
            values[key] as? Boolean ?: default

    override fun getString(key: String, default: String): String = values[key] as? String ?: default
}
