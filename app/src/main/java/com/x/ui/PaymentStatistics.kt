package com.x.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.x.data.PaymentLedger
import com.x.data.PaymentTotals
import com.x.feature.wechat.PaymentKind
import com.x.feature.wechat.RedPacketText
import com.x.ui.components.XTextRow
import com.x.ui.components.XInfoRow

internal data class PaymentStatisticsState(val totals: PaymentTotals? = null, val error: String? = null)

/** 随收款结果和页面恢复自动更新的账号账本。 */
@Composable
internal fun rememberPaymentTotals(owner: String, kind: PaymentKind): PaymentStatisticsState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(owner, kind) { mutableStateOf(PaymentStatisticsState()) }
    DisposableEffect(context, lifecycle, owner, kind) {
        val main = Handler(Looper.getMainLooper())
        val operation = AiUiOperation()
        var active = true
        fun refresh() {
            if (active) operation.run("正在读取统计", block = { PaymentLedger(context).totals(owner, kind) }) {
                it.onSuccess { value -> state = PaymentStatisticsState(value) }
                        .onFailure { state = PaymentStatisticsState(error = "统计读取失败，请返回后重试") }
            }
        }
        val stop = PaymentLedger.observe(owner, kind) { main.post { refresh() } }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        lifecycle.addObserver(observer)
        refresh()
        onDispose { active = false; stop(); lifecycle.removeObserver(observer); operation.cancel() }
    }
    return state
}

/** 收款成功数量、金额和明确失败数量。 */
@Composable
internal fun PaymentStatistics(state: PaymentStatisticsState, redPacket: Boolean) {
    val totals = state.totals
    if (totals == null) { XTextRow("收款统计", state.error ?: "正在读取"); return }
    XInfoRow(if (redPacket) "成功领取" else "成功接收", "${totals.count} 次")
    XInfoRow("累计金额", "¥${RedPacketText.yuan(totals.fen)}")
    XInfoRow("失败次数", "${totals.failures} 次")
}
