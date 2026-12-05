package com.x.data

import android.content.Context
import android.content.SharedPreferences
import com.x.feature.wechat.PaymentKind

internal data class PaymentTotals(val count: Long = 0, val fen: Long = 0, val failures: Long = 0, val status: String = "尚无处理记录")

/** 按账号保存模块确认收款的金额、次数与去重凭据。 */
internal class PaymentLedger(private val prefs: (String) -> SharedPreferences) {
    constructor(context: Context) : this({ owner -> XDataStore.databasePreferences(context, "payment:$owner") })

    private fun <T> transaction(preferences: SharedPreferences, action: () -> T): T =
            if (preferences is DatabasePreferences) preferences.transaction(action) else synchronized(preferences) { action() }

    fun contains(owner: String, kind: PaymentKind, id: String): Boolean =
            prefs(owner).contains("${kind.name}:receipt:$id")

    fun record(owner: String, kind: PaymentKind, id: String, fen: Long): Boolean {
        require(owner.isNotBlank() && id.isNotBlank() && fen > 0)
        val prefs = prefs(owner)
        return transaction(prefs) {
            val receipt = "${kind.name}:receipt:$id"
            if (prefs.contains(receipt)) false else {
                val failed = "${kind.name}:failure:$id"
                check(prefs.edit().putLong(receipt, fen).remove(failed)
                        .putLong("${kind.name}:count", Math.addExact(prefs.getLong("${kind.name}:count", 0), 1))
                        .putLong("${kind.name}:fen", Math.addExact(prefs.getLong("${kind.name}:fen", 0), fen))
                        .putLong("${kind.name}:failures", prefs.getLong("${kind.name}:failures", 0) - if (prefs.contains(failed)) 1 else 0).commit()) {
                    "收款统计保存失败"
                }
                changed(owner, kind); true
            }
        }
    }

    fun failure(owner: String, kind: PaymentKind, id: String): Boolean {
        require(owner.isNotBlank() && id.isNotBlank())
        val prefs = prefs(owner)
        return transaction(prefs) {
            val key = "${kind.name}:failure:$id"
            if (prefs.contains("${kind.name}:receipt:$id") || prefs.contains(key)) false else {
                check(prefs.edit().putBoolean(key, true)
                        .putLong("${kind.name}:failures", Math.addExact(prefs.getLong("${kind.name}:failures", 0), 1)).commit()) {
                    "失败统计保存失败"
                }
                changed(owner, kind); true
            }
        }
    }

    fun status(owner: String, kind: PaymentKind, value: String) {
        check(prefs(owner).edit().putString("${kind.name}:status", value).commit()) { "运行记录保存失败" }
        changed(owner, kind)
    }

    fun totals(owner: String, kind: PaymentKind): PaymentTotals {
        if (owner.isBlank()) return PaymentTotals()
        val prefs = prefs(owner)
        return transaction(prefs) {
            PaymentTotals(prefs.getLong("${kind.name}:count", 0), prefs.getLong("${kind.name}:fen", 0),
                    prefs.getLong("${kind.name}:failures", 0),
                    prefs.getString("${kind.name}:status", null) ?: "尚无处理记录")
        }
    }

    companion object {
        private data class Observer(val owner: String, val kind: PaymentKind, val callback: () -> Unit)
        private val observers = java.util.concurrent.CopyOnWriteArrayList<Observer>()
        fun observe(owner: String, kind: PaymentKind, callback: () -> Unit): () -> Unit {
            val observer = Observer(owner, kind, callback)
            observers.add(observer)
            return { observers.remove(observer) }
        }
        private fun changed(owner: String, kind: PaymentKind) {
            observers.filter { it.owner == owner && it.kind == kind }.forEach { runCatching(it.callback) }
        }
    }
}
