package com.x.feature.wechat

import com.x.core.Reflect
import java.lang.reflect.Method

/** 微信备注、群昵称与昵称的宿主显示名。 */
internal object WeChatNames {
    fun clean(value: String): String = value.filterNot(Char::isISOControl).trim()
    fun display(method: Method?, username: String, talker: String?, fallback: () -> String): String =
            resolve(method, username, talker) ?: clean(fallback()).ifBlank { username }
    fun resolve(method: Method?, username: String, talker: String?): String? {
        if (method == null || username.isBlank()) return null
        return runCatching { Reflect.invoke(null, method, username, talker) as? String }.getOrNull()
                ?.let(::clean)?.takeIf { it.isNotEmpty() && it != username }
    }
}
