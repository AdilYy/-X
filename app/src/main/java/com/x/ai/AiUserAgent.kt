package com.x.ai

import com.x.BuildConfig

/** X模块AI客户端的公开请求标识。 */
internal object AiUserAgent {
    val default: String = "X/${BuildConfig.VERSION_NAME}"
    fun value(custom: String): String = custom.trim().ifBlank { default }
}
