package com.x.ui

import com.x.config.XConfig

/** 启动级设置的生效时机。 */
internal object SettingsRestartPolicy {
    private val defaults = mapOf(
            XConfig.KEY_ENABLED to XConfig.DEFAULT_ENABLED,
            XConfig.KEY_DISABLE_HOT_UPDATE to XConfig.DEFAULT_DISABLE_HOT_UPDATE,
            XConfig.KEY_QQ_DISABLE_HOT_PATCH to XConfig.DEFAULT_QQ_DISABLE_HOT_PATCH
    )

    fun requiresRestart(key: String): Boolean = key in defaults

    fun changedKeys(before: Map<String, *>, after: Map<String, *>): Set<String> = defaults.filter { (key, fallback) ->
        (before[key] as? Boolean ?: fallback) != (after[key] as? Boolean ?: fallback)
    }.keys

    fun changed(before: Map<String, *>, after: Map<String, *>): Boolean = changedKeys(before, after).isNotEmpty()
}

internal data class SettingsNotice(
        val title: String,
        val message: String,
        val needsRestart: Boolean = false,
        val result: com.x.diagnostics.AdaptationCheck.Result? = null,
        val busy: Boolean = false
)
