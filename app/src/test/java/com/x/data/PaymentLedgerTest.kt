package com.x.data

import com.x.diagnostics.MemoryPreferences
import com.x.feature.wechat.PaymentKind
import org.junit.Assert.*
import org.junit.Test

class PaymentLedgerTest {
    @Test fun `重复成功回调与重启后重放只入账一次`() {
        val prefs = MemoryPreferences()
        val first = PaymentLedger { prefs }
        assertTrue(first.record("self", PaymentKind.RED_PACKET, "packet", 123))
        assertFalse(first.record("self", PaymentKind.RED_PACKET, "packet", 123))
        val restarted = PaymentLedger { prefs }
        assertFalse(restarted.record("self", PaymentKind.RED_PACKET, "packet", 456))
        assertEquals(PaymentTotals(1, 123), restarted.totals("self", PaymentKind.RED_PACKET))
    }

    @Test fun `账号和红包转账分开累计且未确认请求不增加金额`() {
        val accounts = HashMap<String, MemoryPreferences>()
        val ledger = PaymentLedger { owner -> accounts.getOrPut(owner) { MemoryPreferences() } }
        ledger.status("alice", PaymentKind.TRANSFER, "已提交，等待确认")
        assertEquals(0L, ledger.totals("alice", PaymentKind.TRANSFER).fen)
        ledger.record("alice", PaymentKind.RED_PACKET, "same", 123)
        ledger.record("alice", PaymentKind.TRANSFER, "same", 456)
        ledger.record("bob", PaymentKind.RED_PACKET, "same", 789)
        assertEquals(123L, ledger.totals("alice", PaymentKind.RED_PACKET).fen)
        assertEquals(456L, ledger.totals("alice", PaymentKind.TRANSFER).fen)
        assertEquals(789L, ledger.totals("bob", PaymentKind.RED_PACKET).fen)
        assertEquals(0L, ledger.totals("bob", PaymentKind.TRANSFER).count)
    }

    @Test fun `非正金额与溢出不污染已有账本`() {
        val prefs = MemoryPreferences()
        val ledger = PaymentLedger { prefs }
        assertThrows(IllegalArgumentException::class.java) { ledger.record("self", PaymentKind.RED_PACKET, "zero", 0) }
        ledger.record("self", PaymentKind.RED_PACKET, "first", Long.MAX_VALUE)
        assertThrows(ArithmeticException::class.java) { ledger.record("self", PaymentKind.RED_PACKET, "overflow", 1) }
        assertFalse(ledger.contains("self", PaymentKind.RED_PACKET, "overflow"))
        assertEquals(Long.MAX_VALUE, ledger.totals("self", PaymentKind.RED_PACKET).fen)
        assertEquals(1L, ledger.totals("self", PaymentKind.RED_PACKET).count)
    }

    @Test fun `失败按支付单号去重且后续成功会纠正失败结案`() {
        val prefs = MemoryPreferences()
        val ledger = PaymentLedger { prefs }
        assertTrue(ledger.failure("self", PaymentKind.RED_PACKET, "one"))
        assertFalse(ledger.failure("self", PaymentKind.RED_PACKET, "one"))
        assertEquals(1L, PaymentLedger { prefs }.totals("self", PaymentKind.RED_PACKET).failures)
        assertTrue(ledger.record("self", PaymentKind.RED_PACKET, "one", 100))
        assertEquals(0L, ledger.totals("self", PaymentKind.RED_PACKET).failures)
        assertFalse(ledger.failure("self", PaymentKind.RED_PACKET, "one"))
        assertEquals(PaymentTotals(1, 100), ledger.totals("self", PaymentKind.RED_PACKET))
    }

    @Test fun `账本变化通知只发送给相同账号和种类且退出后停止`() {
        val ledger = PaymentLedger { MemoryPreferences() }
        var called = 0
        val stop = PaymentLedger.observe("self", PaymentKind.RED_PACKET) { called++ }
        ledger.status("other", PaymentKind.RED_PACKET, "等待")
        ledger.status("self", PaymentKind.TRANSFER, "等待")
        assertEquals(0, called)
        ledger.status("self", PaymentKind.RED_PACKET, "等待")
        assertEquals(1, called)
        stop()
        ledger.status("self", PaymentKind.RED_PACKET, "完成")
        assertEquals(1, called)
    }
}
