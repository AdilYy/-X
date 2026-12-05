package com.x.config

import android.content.SharedPreferences

/** 宿主进程配置来源，未写过的键回落到远端配置。 */
class HostPrefsConfigSource(
        private val host: SharedPreferences?,
        private val remote: ConfigSource?,
        private val refreshed: (() -> Map<String, *>?)? = null
) : ConfigSource {

    override val origin: String = "host-prefs"

    override fun getBoolean(key: String, default: Boolean): Boolean {
        refreshed?.invoke()?.let { return it[key] as? Boolean ?: default }
        val local = host
        if (local != null && local.contains(key)) {
            return try {
                local.getBoolean(key, default)
            } catch (_: Throwable) {
                default
            }
        }
        return remote?.getBoolean(key, default) ?: default
    }

    override fun getString(key: String, default: String): String {
        refreshed?.invoke()?.let { return it[key] as? String ?: default }
        val local = host
        if (local != null && local.contains(key)) {
            return try {
                local.getString(key, default) ?: default
            } catch (_: Throwable) {
                default
            }
        }
        return remote?.getString(key, default) ?: default
    }
}
