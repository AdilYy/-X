package com.x.feature.wechat

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PaymentBehaviorTest {
    @Test fun `收款回调必须仍属于当前账号和有效设置`() {
        assertTrue(PaymentPolicy.mayComplete("self", 4, "self", 4, true, true))
        assertFalse(PaymentPolicy.mayComplete("self", 4, "other", 4, true, true))
        assertFalse(PaymentPolicy.mayComplete("self", 4, "self", 5, true, true))
        assertFalse(PaymentPolicy.mayComplete("self", 4, "self", 4, false, true))
        assertFalse(PaymentPolicy.mayComplete("self", 4, "self", 4, true, false))
    }

    @Test fun `仅处理入站应用卡片并兼容带高位标志的支付类型`() {
        assertTrue(PaymentPolicy.incomingCard(49, 0))
        assertTrue(PaymentPolicy.incomingCard(436207665, 0))
        assertTrue(PaymentPolicy.incomingCard(419430449, 0))
        assertFalse(PaymentPolicy.incomingCard(49, 1))
        assertFalse(PaymentPolicy.incomingCard(1, 0))
        assertFalse(PaymentPolicy.incomingCard(3, 0))
        assertFalse(PaymentPolicy.incomingCard(49, -1))
    }

    @Test fun `白名单空时跳过全部且群和发送者均可匹配`() {
        assertFalse(PaymentPolicy.allows("1", "", "", "group@chatroom", "alice"))
        assertTrue(PaymentPolicy.allows("1", "alice", "", "group@chatroom", "alice"))
        assertTrue(PaymentPolicy.allows("1", "group@chatroom", "", "group@chatroom", "alice"))
        assertFalse(PaymentPolicy.allows("1", "bob", "", "group@chatroom", "alice"))
    }

    @Test fun `黑名单精确匹配并兼容旧名单分隔符`() {
        assertFalse(PaymentPolicy.allows("2", "", "bob，alice\ncarol|dave", "group@chatroom", "alice"))
        assertTrue(PaymentPolicy.allows("2", "", "ali", "group@chatroom", "alice"))
        assertTrue(PaymentPolicy.allows("0", "", "alice", "group@chatroom", "alice"))
        assertFalse(PaymentPolicy.allows("9", "", "", "alice", "alice"))
    }

    @Test fun `毫秒延迟默认零并夹在零到六十秒之间`() {
        assertEquals(0L, PaymentPolicy.delay(""))
        assertEquals(0L, PaymentPolicy.delay("-1"))
        assertEquals(0L, PaymentPolicy.delay("999999999999999999999999"))
        assertEquals(125L, PaymentPolicy.delay("125"))
        assertEquals(60000L, PaymentPolicy.delay("120000"))
    }

    @Test fun `支付延迟从消息到达计时且零延迟不额外等待`() {
        assertEquals(75L, PaymentPolicy.remainingDelay(125, 50))
        assertEquals(0L, PaymentPolicy.remainingDelay(125, 150))
        assertEquals(0L, PaymentPolicy.remainingDelay(0, 20))
        assertEquals(125L, PaymentPolicy.remainingDelay(125, -1))
    }

    @Test fun `领取凭据不要求拆包阶段才有的retcode`() {
        val response = JSONObject().put("sendId", "packet").put("timingIdentifier", "timing")
        assertEquals("timing", PaymentResponses.timing(0, response, "packet"))
        assertNull(PaymentResponses.timing(1, response, "packet"))
        assertNull(PaymentResponses.timing(0, response, "other"))
        assertNull(PaymentResponses.timing(0, response.put("retcode", -1), "packet"))
    }

    @Test fun `只统计明确拆包成功且金额大于零的响应`() {
        val response = JSONObject().put("sendId", "packet").put("retcode", 0).put("receiveStatus", 2).put("amount", 123)
        assertEquals(123L, PaymentResponses.redPacketFen(0, response, "packet"))
        assertNull(PaymentResponses.redPacketFen(0, response, "other"))
        assertNull(PaymentResponses.redPacketFen(1, response, "packet"))
        assertNull(PaymentResponses.redPacketFen(0, response.put("receiveStatus", 1), "packet"))
        assertNull(PaymentResponses.redPacketFen(0, response.put("receiveStatus", 2).put("amount", 0), "packet"))
    }

    @Test fun `转账业务失败空响应及网络错误都不计收款`() {
        assertTrue(PaymentResponses.transferConfirmed(0, JSONObject()))
        assertTrue(PaymentResponses.transferConfirmed(0, JSONObject().put("retcode", 0)))
        assertFalse(PaymentResponses.transferConfirmed(0, null))
        assertFalse(PaymentResponses.transferConfirmed(1, JSONObject()))
        assertFalse(PaymentResponses.transferConfirmed(0, JSONObject().put("retcode", -1)))
        assertFalse(PaymentResponses.transferConfirmed(0, JSONObject().put("intercept_win", JSONObject())))
        assertFalse(PaymentResponses.transferConfirmed(0, JSONObject().put("real_name_info", JSONObject().put("guide_flag", "1"))))
    }

    @Test fun `待收转账保留明确的收款账号和分币金额`() {
        val xml = "<msg><appmsg><type>2000</type><wcpayinfo><transcationid>transaction</transcationid>" +
                "<transferid>transfer</transferid><payer_username>alice</payer_username><receiver_username>self</receiver_username>" +
                "<total_fee>123</total_fee><paysubtype>1</paysubtype></wcpayinfo></appmsg></msg>"
        val value = requireNotNull(TransferMessageParser.parse(xml, "other"))
        assertEquals(123, value.totalFee)
        assertEquals("alice", value.payer)
        assertEquals("self", value.receiver)
        assertTrue(value.pending)
        assertFalse(value.copy(paySubtype = "3").pending)
        assertNull(TransferMessageParser.parse(xml.replace("<total_fee>123", "<total_fee>-1"), "other"))
    }

    @Test fun `转账构造参数按完整签名匹配金额及群聊`() {
        val transfer = TransferMessageInfo("tx", "transfer", 123, "alice", "self", 88, "1", "attach")
        val request = TransferOperationFactory.create(TransferRequest::class.java, transfer, "group@chatroom") as TransferRequest
        assertEquals("confirm", request.operation)
        assertEquals("group@chatroom", request.group)
        assertEquals(123, request.fen)
        assertEquals("attach", request.attach)
        assertEquals("", (TransferOperationFactory.create(TransferRequest::class.java, transfer, "alice") as TransferRequest).group)
        assertNull(TransferOperationFactory.create(String::class.java, transfer, "alice"))
    }

    class TransferRequest(val transaction: String, val id: String, val fen: Int, val operation: String,
                          val payer: String, val invalid: Int, val extra: String, val group: String, val scene: Int,
                          val token: String, val map: Map<*, *>?, val timestamp: Long, val title: String, val attach: String)
}
