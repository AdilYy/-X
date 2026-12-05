package com.x.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 数据管理确认窗的单次提交和关闭生命周期。 */
internal class DataActionConfirmationState {
    class Request(val target: ClearTarget) {
        var visible by mutableStateOf(true)
        var submitted = false
    }

    var request by mutableStateOf<Request?>(null)
        private set

    fun open(target: ClearTarget) { if (request == null) request = Request(target) }
    fun dismiss() { request?.visible = false }

    fun confirm() {
        val current = request ?: return
        if (!current.visible || current.submitted) return
        current.submitted = true
        current.visible = false
    }

    fun finish(current: Request): ClearTarget? {
        if (request !== current || current.visible) return null
        request = null
        return current.target.takeIf { current.submitted }
    }
}
