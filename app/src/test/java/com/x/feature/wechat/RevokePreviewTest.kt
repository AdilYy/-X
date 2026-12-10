package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 撤回提示原文：所有消息类型都必须有可读占位。 */
class RevokePreviewTest {

    private fun text(type: Int, content: String?, isSend: Int = 0): String =
            RevokePreview.of(type, content, isSend, selfRow = false)

    private fun selfRow(type: Int, content: String?): String =
            RevokePreview.of(type, content, 1, selfRow = true)

    @Test
    fun `文本照原文显示并去掉群前缀`() {
        assertEquals("你好", text(1, "你好"))
        assertEquals("你好", text(1, "wxid_a:\n你好"))
        assertEquals("你好", selfRow(SELF_ROW, "你好"))
    }

    @Test
    fun `自撤回行只剩数字占位时不当作原文`() {
        // 宿主改写引用消息时正文会变成「1」，不能把它贴进提示。
        assertEquals("[消息]", selfRow(SELF_ROW, "1"))
        assertEquals("[消息]", selfRow(SELF_ROW, "23"))
        // 正常的短文本仍然照原样显示。
        assertEquals("好", selfRow(SELF_ROW, "好"))
    }

    @Test
    fun `常见消息类型各有占位`() {
        assertEquals("[图片]", text(3, null))
        assertEquals("[语音]", text(34, null))
        assertEquals("[名片]", text(42, null))
        assertEquals("[视频]", text(43, null))
        assertEquals("[动画表情]", text(47, null))
        assertEquals("[位置]", text(48, null))
        // 好友验证、通话记录、系统提示微信不允许撤回，不做专门文案。
        assertEquals("[消息]", text(37, null))
        assertEquals("[消息]", text(50, null))
        assertEquals("[消息]", text(10000, "系统提示"))
        assertEquals("[消息]", text(10002, "系统提示"))
    }

    @Test
    fun `动画表情只给占位`() {
        // 表情文字随正文被改写丢失，不再尝试取值，统一只给占位。
        val emoji = "<msg><emoji md5=\"abc\" len=\"123\" text=\"臭\"/></msg>"
        assertEquals("[动画表情]", text(47, emoji))
        assertEquals("[动画表情]", selfRow(SELF_ROW, emoji))
        assertEquals("[动画表情]", text(47, "<msg><emoji md5=\"abc\" len=\"123\"/></msg>"))
        // 宿主改写的摘要串也不能贴进提示。
        val digest = "wxid_0example000000:1795987554901:0:6963300430027e72e36b4a4d5082eed5::0"
        assertEquals("[动画表情]", text(47, digest))
        assertEquals("[动画表情]", selfRow(47, digest))
    }

    @Test
    fun `appmsg 子类型分别给占位`() {
        assertEquals("[链接]", text(49, appMsg(5)))
        assertEquals("[文件]", text(49, appMsg(6)))
        assertEquals("[动画表情]", text(49, appMsg(8)))
        assertEquals("[聊天记录]", text(49, appMsg(19)))
        assertEquals("[小程序]", text(49, appMsg(33)))
        assertEquals("[小程序]", text(49, appMsg(36)))
        assertEquals("[视频号]", text(49, appMsg(51)))
        assertEquals("[视频号]", text(49, appMsg(54)))
        assertEquals("[直播]", text(49, appMsg(63)))
        assertEquals("[群公告]", text(49, appMsg(87)))
        // 转账、红包不允许撤回，不保留专门文案。
        assertEquals("[消息]", text(49, appMsg(2011)))
        assertEquals("[消息]", text(49, appMsg(2001)))
        assertEquals("[链接]", text(49, appMsg(9999)))
    }

    @Test
    fun `转账和红包只给通用占位`() {
        assertEquals("[消息]", text(49, appMsg(2000, "<feedesc>￥100</feedesc>")))
        assertEquals("[消息]", text(49, appMsg(2001, "<title>恭喜发财，大吉大利</title>")))
        assertEquals("[链接] 某卡片", text(49, appMsg(9999, "<title>某卡片</title>")))
    }

    @Test
    fun `新版音乐卡片按子类型 76 识别`() {
        assertEquals("[音乐]", text(49, appMsg(76)))
        assertEquals("[音乐]", text(0x3E000031.toInt(), appMsg(76)))
    }

    @Test
    fun `引用按列表显示回复正文`() {
        val xml = appMsg(57, "<title>回复的内容</title>" +
                "<refermsg><type>1</type><title>被引用的标题</title></refermsg>")
        assertEquals("回复的内容", text(49, xml))
        assertEquals("回复的内容", selfRow(SELF_ROW, xml))
        // 回复正文是空的，列表才会退化成占位。
        assertEquals("[引用消息]", text(49, appMsg(57)))
    }

    @Test
    fun `位置和名片带上正文里的名字`() {
        val location = "<msg><location x=\"1\" label=\"芙蓉区\" poiname=\"高岭小区(纵二路东)\"/></msg>"
        assertEquals("[位置] 高岭小区(纵二路东)", text(48, location))
        assertEquals("[位置] 高岭小区(纵二路东)", selfRow(SELF_ROW, location))
        assertEquals("[位置] 芙蓉区", text(48, "<msg><location x=\"1\" label=\"芙蓉区\"/></msg>"))
        val card = "<msg bigheadimgurl=\"\" nickname=\"张三\" username=\"wxid_a\"/>"
        assertEquals("[名片] 张三", text(42, card))
        assertEquals("[名片] 张三", selfRow(SELF_ROW, card))
    }

    @Test
    fun `卡片标题拼在占位后面`() {
        assertEquals("[音乐] 歌名", text(49, appMsg(76, "<title>歌名</title>")))
        assertEquals("[链接] 文章标题", text(49, appMsg(5, "<title>文章标题</title>")))
        assertEquals("[文件] 报表.pdf", text(49, appMsg(6, "<title>报表.pdf</title>")))
        assertEquals("[音乐] 歌名", selfRow(SELF_ROW, appMsg(76, "<title>歌名</title>")))
    }

    @Test
    fun `未知类型统一给消息`() {
        assertEquals("[消息]", text(9999, "任意"))
        assertEquals("[消息]", text(1, " "))
        assertEquals("[消息]", text(1, "你撤回了一条消息"))
        assertEquals("[消息]", text(1, "\$wxid_a\$"))
    }

    @Test
    fun `自撤回行丢掉类型后按正文标签反推`() {
        assertEquals("[语音]", selfRow(SELF_ROW, "<msg><voicemsg length=\"2000\"/></msg>"))
        assertEquals("[图片]", selfRow(SELF_ROW, "<msg><img aeskey=\"k\"/></msg>"))
        assertEquals("[视频]", selfRow(SELF_ROW, "<msg><videomsg/></msg>"))
        assertEquals("[动画表情]", selfRow(SELF_ROW, "<msg><emoji md5=\"m\"/></msg>"))
        assertEquals("[位置]", selfRow(SELF_ROW, "<msg><location x=\"1\"/></msg>"))
        assertEquals("[链接]", selfRow(SELF_ROW, appMsg(5)))
    }

    @Test
    fun `群前缀的 XML 不会被当成正文贴出来`() {
        val quote = "wxid_a:\n" + appMsg(57, "<title>被引用的标题</title>")
        val music = "wxid_a:\n" + appMsg(3)
        val article = "wxid_a:\n" + appMsg(5)
        assertEquals("被引用的标题", text(49, quote))
        assertEquals("[音乐]", text(49, music))
        assertEquals("[链接]", text(49, article))
        assertEquals("被引用的标题", selfRow(SELF_ROW, quote))
        assertEquals("[音乐]", selfRow(SELF_ROW, music))
        assertEquals("[链接]", selfRow(SELF_ROW, article))
    }

    @Test
    fun `任何类型都不会把 XML 原文显示出来`() {
        val xml = appMsg(5, "<title>t</title>")
        val samples = listOf(
                text(1, xml), text(3, xml), text(49, xml), text(10000, xml),
                selfRow(SELF_ROW, xml), selfRow(SELF_ROW, "wxid_a:\n$xml")
        )
        samples.forEach { assertEquals(false, it.contains("<")) }
    }

    @Test
    fun `自撤回行没有可用正文时不贴别的消息`() {
        assertEquals("[消息]", selfRow(SELF_ROW, null))
        assertEquals("[消息]", selfRow(SELF_ROW, ""))
        assertEquals("[消息]", selfRow(SELF_ROW, "你撤回了一条消息:2"))
    }

    private fun appMsg(type: Int, extra: String = ""): String =
            "<msg><appmsg><type>$type</type>$extra</appmsg></msg>"

    private companion object {
        const val SELF_ROW = 0x37000031
    }
}
