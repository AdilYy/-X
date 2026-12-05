package com.x.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.x.config.XConfig

/** 当前进程中等待重新载入的设置与适配结果。 */
internal data class PendingRestart(val reasons: Map<String, String> = emptyMap()) {
    val suggestedOnly: Boolean get() = reasons.keys == setOf("adaptation")
    val title: String get() = if (suggestedOnly) "建议重启" else "待重启生效"
    val summary: String get() = reasons.values.joinToString("\n")
    val isPending: Boolean get() = reasons.isNotEmpty()
}

internal class RestartChanges {
    private var baseline: Map<String, *>? = null
    private var settings = emptyMap<String, String>()
    private val operations = linkedMapOf<String, String>()

    fun capture(values: Map<String, *>) {
        if (baseline == null) baseline = values.toMap()
    }

    fun update(values: Map<String, *>) {
        capture(values)
        settings = SettingsRestartPolicy.changedKeys(baseline.orEmpty(), values).associateWith { key ->
            val label = if (key == XConfig.KEY_ENABLED) "模块总开关" else "屏蔽热更新"
            "「$label」已修改，重启后生效。"
        }
    }

    fun record(id: String, reason: String?) {
        if (reason.isNullOrBlank()) operations.remove(id) else operations[id] = reason
    }

    fun snapshot(): PendingRestart = PendingRestart(settings + operations)
}

internal object PendingRestartState {
    private val changes = RestartChanges()
    var pending by mutableStateOf(PendingRestart())
        private set

    @Synchronized
    fun capture(values: Map<String, *>) = changes.capture(values)

    @Synchronized
    fun updateSettings(values: Map<String, *>) {
        changes.update(values)
        pending = changes.snapshot()
    }

    @Synchronized
    fun record(id: String, reason: String?) {
        changes.record(id, reason)
        pending = changes.snapshot()
    }
}
