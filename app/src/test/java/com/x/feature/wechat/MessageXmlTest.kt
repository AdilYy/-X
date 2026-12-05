package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** MessageXml 的纯 JVM 单测。 */
class MessageXmlTest {

    /** 群聊前缀按 wxid 与冒号换行取，自发消息无前缀。 */
    @Test
    fun groupPrefixExtractsWxid() {
        val content = "wxid_abc:\n<msg/>"
        assertEquals("wxid_abc:\n", MessageXml.groupPrefix(content, 0))
        assertNull(MessageXml.groupPrefix(content, 1))
        assertNull(MessageXml.groupPrefix(null, 0))
        assertNull(MessageXml.groupPrefix("<msg/>", 0))
        assertNull(MessageXml.groupPrefix("no prefix here", 0))
    }

    /** 正文去掉群聊前缀。 */
    @Test
    fun bodyOfStripsPrefix() {
        assertEquals("<msg/>", MessageXml.bodyOf("wxid_abc:\n<msg/>", 0))
        assertEquals("wxid_abc:\n<msg/>", MessageXml.bodyOf("wxid_abc:\n<msg/>", 1))
        assertEquals("", MessageXml.bodyOf(null, 0))
        assertEquals("plain", MessageXml.bodyOf("plain", 0))
    }

    /** 改写后的正文拼回群聊前缀。 */
    @Test
    fun withGroupPrefixReattaches() {
        assertEquals("wxid_abc:\n<new/>", MessageXml.withGroupPrefix("wxid_abc:\n<old/>", 0, "<new/>"))
        assertEquals("<new/>", MessageXml.withGroupPrefix("wxid_abc:\n<old/>", 1, "<new/>"))
        assertEquals("<new/>", MessageXml.withGroupPrefix(null, 0, "<new/>"))
    }

    /** appmsg 子类型按 type 标签解析。 */
    @Test
    fun appMsgSubtypeParsesType() {
        assertEquals(57, MessageXml.appMsgSubtype("<msg><type>57</type></msg>"))
        assertEquals(2000, MessageXml.appMsgSubtype("<msg><type> 2000 </type></msg>"))
        assertEquals(-1, MessageXml.appMsgSubtype("<msg></msg>"))
        assertEquals(-1, MessageXml.appMsgSubtype("<type>99999999999999</type>"))
        assertEquals(-1, MessageXml.appMsgSubtype(null))
        assertEquals(-1, MessageXml.appMsgSubtype(""))
    }

    @Test
    fun appMsgSubtypeIgnoresNestedReferType() {
        val nested = "<msg><appmsg><type>76</type><refermsg><type>57</type></refermsg></appmsg></msg>"
        assertEquals(76, MessageXml.appMsgSubtype(nested))
    }

    /** 转账按 2000 与 2011 子类型判定，红包 2001 不算。 */
    @Test
    fun isTransferDetectsSubtypes() {
        assertTrue(MessageXml.isTransfer("<msg><type>2000</type></msg>"))
        assertTrue(MessageXml.isTransfer("<msg><type>2011</type></msg>"))
        assertFalse(MessageXml.isTransfer("<msg><type>2001</type></msg>"))
        assertFalse(MessageXml.isTransfer("<msg><type>57</type></msg>"))
        assertFalse(MessageXml.isTransfer(null))
        assertFalse(MessageXml.isTransfer(""))
    }

    /** wcpayinfo 带单号字段时判定为转账。 */
    @Test
    fun isTransferDetectsWcpayinfo() {
        assertTrue(MessageXml.isTransfer("<msg><wcpayinfo><transcationid>abc</transcationid></wcpayinfo></msg>"))
        assertTrue(MessageXml.isTransfer("<msg><wcpayinfo><transferid>abc</transferid></wcpayinfo></msg>"))
        assertTrue(MessageXml.isTransfer("<msg><wcpayinfo>transfer_id=abc</wcpayinfo></msg>"))
        assertTrue(MessageXml.isTransfer("<msg><wcpayinfo>TRANSFEROPERATION</wcpayinfo></msg>"))
        assertFalse(MessageXml.isTransfer("<msg><wcpayinfo><payid>abc</payid></wcpayinfo></msg>"))
        assertFalse(MessageXml.isTransfer("<msg><transcationid>abc</transcationid></msg>"))
    }

    /** 引用需 type 57 且带 title。 */
    @Test
    fun isQuoteRequiresType57AndTitle() {
        assertTrue(MessageXml.isQuote("<msg><type>57</type><title>hi</title></msg>"))
        assertFalse(MessageXml.isQuote("<msg><type>57</type></msg>"))
        assertFalse(MessageXml.isQuote("<msg><type>49</type><title>hi</title></msg>"))
        assertFalse(MessageXml.isQuote(null))
    }

    /** escapeXml 的转义顺序。 */
    @Test
    fun escapeXmlEscapesInOrder() {
        assertEquals("a&amp;b&lt;c&gt;d", MessageXml.escapeXml("a&b<c>d"))
        assertEquals("", MessageXml.escapeXml(null))
        assertEquals("", MessageXml.escapeXml(""))
    }

    /** unescapeXml 的反转义顺序。 */
    @Test
    fun unescapeXmlUnescapesInOrder() {
        assertEquals("<title>&", MessageXml.unescapeXml("&lt;title&gt;&amp;"))
        assertEquals("\"x\" 'y' 'z'", MessageXml.unescapeXml("&quot;x&quot; &apos;y&apos; &#39;z&#39;"))
        assertEquals("&lt;", MessageXml.unescapeXml("&amp;lt;"))
        assertEquals("", MessageXml.unescapeXml(null))
    }

    /** xmlTag 去 CDATA 壳并反转义。 */
    @Test
    fun xmlTagUnwrapsCdataAndUnescapes() {
        assertEquals("a & b", MessageXml.xmlTag("<msg><title><![CDATA[a &amp; b]]></title></msg>", "title"))
        assertEquals("a<b", MessageXml.xmlTag("<title>a&lt;b</title>", "title"))
        assertEquals("", MessageXml.xmlTag(null, "title"))
        assertEquals("", MessageXml.xmlTag("<msg><title>x</title></msg>", "des"))
    }

    /** xmlRawTag 去 CDATA 壳但保留实体。 */
    @Test
    fun xmlRawTagKeepsEntities() {
        assertEquals("a &amp; b", MessageXml.xmlRawTag("<msg><title><![CDATA[a &amp; b]]></title></msg>", "title"))
        assertEquals("a&lt;b", MessageXml.xmlRawTag("<title>a&lt;b</title>", "title"))
        assertEquals("", MessageXml.xmlRawTag(null, "title"))
    }

    /** xmlSection 返回含标签的完整片段。 */
    @Test
    fun xmlSectionReturnsWholeTag() {
        val body = "<msg><refermsg><type>1</type></refermsg></msg>"
        assertEquals("<refermsg><type>1</type></refermsg>", MessageXml.xmlSection(body, "refermsg"))
        assertEquals("", MessageXml.xmlSection(body, "title"))
        assertEquals("", MessageXml.xmlSection(null, "refermsg"))
    }

    /** 首个同名标签与全部同名标签的替换。 */
    @Test
    fun replaceTags() {
        val body = "<msg><title>a</title><title>b</title></msg>"
        assertEquals("<msg><title>X</title><title>b</title></msg>",
                MessageXml.replaceFirstTag(body, "title", "X"))
        assertEquals("<msg><title>X</title><title>X</title></msg>",
                MessageXml.replaceTagIfPresent(body, "title", "X"))
        assertEquals("<title>&lt;&amp;&gt;</title>",
                MessageXml.replaceFirstTag("<title>a</title>", "title", "<&>"))
        assertEquals(body, MessageXml.replaceTagIfPresent(body, "des", "X"))
    }

    /** 转账金额按分字段换算成元。 */
    @Test
    fun transferAmountYuanFromFen() {
        assertEquals("12.34", MessageXml.transferAmountYuan("<msg><wcpayinfo><total_fee>1234</total_fee></wcpayinfo></msg>"))
        assertEquals("1", MessageXml.transferAmountYuan("<msg><fee>100</fee></msg>"))
        assertEquals("0.01", MessageXml.transferAmountYuan("<msg><feederval>1</feederval></msg>"))
    }

    /** feedesc 的 ￥ 金额优先于分字段。 */
    @Test
    fun transferAmountYuanFeedescTakesPriority() {
        assertEquals("6.66", MessageXml.transferAmountYuan("<msg><feedesc>￥6.66</feedesc><total_fee>1234</total_fee></msg>"))
        assertEquals("8", MessageXml.transferAmountYuan("<msg><title>转账 8 元 给你</title></msg>"))
        assertEquals("", MessageXml.transferAmountYuan("<msg><feedesc>无金额</feedesc></msg>"))
    }

    /** 转账展示文本优先用金额。 */
    @Test
    fun transferDisplayText() {
        assertEquals("￥12.34", MessageXml.transferDisplayText("<msg><total_fee>1234</total_fee></msg>"))
        assertEquals("收到转账", MessageXml.transferDisplayText("<msg><feedesc>收到转账</feedesc></msg>"))
    }

    /** 输入金额规范化成元字符串。 */
    @Test
    fun amountInputToDisplayYuan() {
        assertEquals("1234.50", MessageXml.amountInputToDisplayYuan("￥1,234.50"))
        assertEquals("5", MessageXml.amountInputToDisplayYuan("5"))
        assertEquals("5.5", MessageXml.amountInputToDisplayYuan("¥5.5元"))
        assertNull(MessageXml.amountInputToDisplayYuan("1.234"))
        assertNull(MessageXml.amountInputToDisplayYuan(null))
    }

    /** 输入金额换算成分。 */
    @Test
    fun amountInputToFen() {
        assertEquals(1234L, MessageXml.amountInputToFen("12.34"))
        assertEquals(1L, MessageXml.amountInputToFen("0.01"))
        assertEquals(500L, MessageXml.amountInputToFen("5."))
        assertEquals(100L, MessageXml.amountInputToFen("￥1"))
        assertNull(MessageXml.amountInputToFen("abc"))
        assertNull(MessageXml.amountInputToFen("-1"))
        assertNull(MessageXml.amountInputToFen(null))
    }

    /** 分格式化成元字符串。 */
    @Test
    fun formatYuan() {
        assertEquals("12.34", MessageXml.formatYuan(1234L))
        assertEquals("1", MessageXml.formatYuan(100L))
        assertEquals("0.01", MessageXml.formatYuan(1L))
        assertEquals("0", MessageXml.formatYuan(0L))
    }

    /** 改转账写回分字段与 ￥ 文案。 */
    @Test
    fun updateTransferBodyWritesFenAndDisplay() {
        val body = "<msg><appmsg><wcpayinfo><total_fee>100</total_fee><feedesc>￥1.00</feedesc></wcpayinfo><title>收到转账￥1.00元</title></appmsg></msg>"
        val updated = MessageXml.updateTransferBody(body, "5")!!
        assertEquals("500", MessageXml.xmlTag(updated, "total_fee"))
        assertEquals("￥5", MessageXml.xmlTag(updated, "feedesc"))
        assertEquals("收到转账￥5元", MessageXml.xmlTag(updated, "title"))
        assertFalse(body == updated)
    }

    /** 非法金额与无可改字段时不改写。 */
    @Test
    fun updateTransferBodyRejectsInvalidAmount() {
        val body = "<msg><total_fee>100</total_fee></msg>"
        assertNull(MessageXml.updateTransferBody(body, "abc"))
        assertNull(MessageXml.updateTransferBody(body, "1.234"))
        assertNull(MessageXml.updateTransferBody(body, null))
        val noField = "<msg><des>无字段</des></msg>"
        assertEquals(noField, MessageXml.updateTransferBody(noField, "5"))
    }

    /** 引用优先取嵌套 appmsg 的 title。 */
    @Test
    fun quoteReferTextPrefersNestedTitle() {
        val body = "<msg><appmsg><title>回复</title><refermsg><type>49</type><content>&lt;msg&gt;&lt;appmsg&gt;&lt;title&gt;被引用的话&lt;/title&gt;&lt;/appmsg&gt;&lt;/msg&gt;</content></refermsg></appmsg></msg>"
        assertEquals("被引用的话", MessageXml.quoteReferText(body))
    }

    /** 引用回退到明文 content。 */
    @Test
    fun quoteReferTextFallsBackToContent() {
        val body = "<msg><refermsg><type>1</type><content>你好 &amp; 世界</content></refermsg></msg>"
        assertEquals("你好 & 世界", MessageXml.quoteReferText(body))
    }

    /** 引用回退到被引用人昵称。 */
    @Test
    fun quoteReferTextFallsBackToDisplayName() {
        val body = "<msg><refermsg><content>&lt;msg&gt;&lt;/msg&gt;</content><displayname>张三</displayname></refermsg></msg>"
        assertEquals("张三", MessageXml.quoteReferText(body))
    }

    /** 引用展示文本拼接回复与被引用内容。 */
    @Test
    fun quoteDisplayTextAppendsQuoted() {
        val body = "<msg><title>回复</title><refermsg><content>被引</content></refermsg></msg>"
        assertEquals("回复\n\n引用：被引", MessageXml.quoteDisplayText(body))
        assertEquals("回复", MessageXml.quoteDisplayText("<msg><title>回复</title></msg>"))
    }

    /** 改引用只改 refermsg 副本。 */
    @Test
    fun updateQuoteBodyOnlyChangesCopy() {
        val body = "<msg><appmsg><title>旧回复</title><refermsg><type>1</type><content>旧引用</content><title>旧引用标题</title></refermsg><des>保留</des></appmsg></msg>"
        val updated = MessageXml.updateQuoteBody(body, "新回复", "新引用")
        assertEquals("新回复", MessageXml.xmlTag(updated, "title"))
        assertTrue(updated.contains("<content>新引用</content>"))
        // content 能替换时不碰 refermsg 的 title，否则嵌套 XML 会被冲成裸文本。
        assertTrue(updated.contains("<title>旧引用标题</title>"))
        assertTrue(updated.contains("<des>保留</des>"))
        assertTrue(body.contains("旧回复"))
        assertTrue(body.contains("旧引用"))
        assertFalse(body == updated)
    }

    /** content 里没有正文时把引用文本写进 refermsg 的 title。 */
    @Test
    fun updateQuoteBodyFallsBackToReferTitle() {
        val body = "<msg><title>旧回复</title><refermsg><type>3</type><title>旧标题</title></refermsg></msg>"
        val updated = MessageXml.updateQuoteBody(body, "新回复", "新引用")
        assertEquals("新回复", MessageXml.xmlTag(updated, "title"))
        assertTrue(updated.contains("<title>新引用</title>"))
    }

    /** 被引用文本为空时不改 refermsg。 */
    @Test
    fun updateQuoteBodySkipsBlankQuoted() {
        val body = "<msg><title>旧回复</title><refermsg><content>旧引用</content><title>旧标题</title></refermsg></msg>"
        val nullQuoted = MessageXml.updateQuoteBody(body, "新回复", null)
        assertEquals("新回复", MessageXml.xmlTag(nullQuoted, "title"))
        assertTrue(nullQuoted.contains("<content>旧引用</content>"))
        assertTrue(nullQuoted.contains("<title>旧标题</title>"))
        val blankQuoted = MessageXml.updateQuoteBody(body, "新回复", "   ")
        assertEquals(nullQuoted, blankQuoted)
    }

    /** 引用区用 CDATA 包裹时，只改回复文字不重写引用区。 */
    @Test
    fun updateQuoteBodyKeepsCdataReferContent() {
        val body = "<msg><title>旧回复</title><refermsg><type>1</type>" +
                "<content><![CDATA[被引用]]></content></refermsg></msg>"
        val updated = MessageXml.updateQuoteBody(body, "新回复", "被引用")
        assertEquals("新回复", MessageXml.xmlTag(updated, "title"))
        assertTrue(updated.contains("<content><![CDATA[被引用]]></content>"))
    }

    /** 取 refermsg 里指回原消息的 svrid。 */
    @Test
    fun referSvrIdReadsNestedSvrId() {
        val body = "<msg><refermsg><type>1</type><svrid>1234567890</svrid><content>旧引用</content></refermsg></msg>"
        assertEquals("1234567890", MessageXml.referSvrId(body))
        assertEquals("", MessageXml.referSvrId("<msg><title>回复</title></msg>"))
        assertEquals("", MessageXml.referSvrId(null))
    }

    /** 日志摘要按正文与 XML 分别截断。 */
    @Test
    fun briefFormatsSummary() {
        assertEquals("空", MessageXml.brief(null))
        assertEquals("空", MessageXml.brief(""))
        assertEquals("XML 6 字", MessageXml.brief("<msg/>"))
        assertEquals("长度 2，「ab」", MessageXml.brief("ab"))
        assertTrue(MessageXml.brief("a  b   c").startsWith("长度 "))
    }
}
