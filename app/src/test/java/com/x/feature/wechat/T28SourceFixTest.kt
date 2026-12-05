package com.x.feature.wechat

import com.x.config.XSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/** 对照 X 源修复后的纯逻辑单测。 */
class T28SourceFixTest {

    /** 图标资源名按竖线拆分。 */
    @Test
    fun splitsIconNames() {
        assertEquals(listOf("icons_filled_share"), MenuIcons.names(MenuIcons.ICON_SHARE))
        assertEquals(4, MenuIcons.names(MenuIcons.ICON_EDIT).size)
    }

    /** 空图标资源名返回空列表。 */
    @Test
    fun emptyIconNames() {
        assertTrue(MenuIcons.names(null).isEmpty())
        assertTrue(MenuIcons.names("").isEmpty())
    }

    /** 转发资源名推断为转发图标。 */
    @Test
    fun detectsShareIcon() {
        assertEquals(MenuIconKind.SHARE, MenuIcons.kindOf(MenuIcons.names(MenuIcons.ICON_SHARE)))
    }

    /** 下载资源名推断为保存图标。 */
    @Test
    fun detectsDownloadIcon() {
        assertEquals(MenuIconKind.DOWNLOAD, MenuIcons.kindOf(MenuIcons.names(MenuIcons.ICON_DOWNLOAD)))
    }

    /** 编辑资源名推断为编辑图标。 */
    @Test
    fun detectsEditIcon() {
        assertEquals(MenuIconKind.EDIT, MenuIcons.kindOf(MenuIcons.names(MenuIcons.ICON_EDIT)))
    }

    /** 未知资源名不生成自绘图标。 */
    @Test
    fun unknownIconNames() {
        assertNull(MenuIcons.kindOf(listOf("icons_unknown")))
        assertNull(MenuIcons.fallback(listOf("icons_unknown")))
    }

    /** 普通消息显示时间。 */
    @Test
    fun acceptsNormalMessageTime() {
        assertTrue(MessageTimeLogic.accepts(1700000000L, 1, "wxid_test"))
        assertTrue(MessageTimeLogic.accepts(1700000000L, 34, "wxid_test"))
    }

    /** 系统消息与零时间戳不显示时间。 */
    @Test
    fun rejectsSystemMessageTime() {
        assertFalse(MessageTimeLogic.accepts(0L, 1, "wxid_test"))
        assertFalse(MessageTimeLogic.accepts(1700000000L, 10000, "wxid_test"))
    }

    /** 公众号与服务号会话不显示时间。 */
    @Test
    fun rejectsOfficialAccountTime() {
        assertFalse(MessageTimeLogic.accepts(1700000000L, 1, "gh_abc123"))
        assertFalse(MessageTimeLogic.accepts(1700000000L, 1, "qqmail"))
    }

    /** appmsg 高位标记不影响真实类型判定。 */
    @Test
    fun acceptsHighBitAppMessage() {
        assertTrue(MessageTimeLogic.accepts(1700000000L, 0x19000031, "wxid_test"))
    }

    /** 默认时间格式按时分秒渲染。 */
    @Test
    fun formatsDefaultMessageTime() {
        val config = FakeConfig()
        assertTrue(Regex("\\d{2}:\\d{2}:\\d{2}").matches(MessageTimeLogic.format(0L, config)))
    }

    /** 自定义时间格式生效。 */
    @Test
    fun formatsCustomMessageTime() {
        val config = FakeConfig(mapOf(XSettings.KEY_MESSAGE_TIME_PATTERN to "yyyy"))
        assertTrue(Regex("\\d{4}").matches(MessageTimeLogic.format(0L, config)))
    }

    /** 非法时间格式回退到默认值。 */
    @Test
    fun fallsBackOnBadPattern() {
        val config = FakeConfig(mapOf(XSettings.KEY_MESSAGE_TIME_PATTERN to "  "))
        assertTrue(Regex("\\d{2}:\\d{2}:\\d{2}").matches(MessageTimeLogic.format(0L, config)))
    }

    /** 同一线程上的缓存格式化器随语言变化更新。 */
    @Test
    fun messageTimeFormatterTracksLocale() {
        val english = MessageTimeLogic.format(0L, "MMMM", Locale.US, TimeZone.getTimeZone("UTC"))
        val french = MessageTimeLogic.format(0L, "MMMM", Locale.FRANCE, TimeZone.getTimeZone("UTC"))
        assertNotEquals(english, french)
    }

    /** 同一线程上的缓存格式化器随时区变化更新。 */
    @Test
    fun messageTimeFormatterTracksTimeZone() {
        val utc = MessageTimeLogic.format(0L, "yyyy-MM-dd HH", Locale.US, TimeZone.getTimeZone("UTC"))
        val pacific = MessageTimeLogic.format(
                0L, "yyyy-MM-dd HH", Locale.US, TimeZone.getTimeZone("America/Los_Angeles")
        )
        assertNotEquals(utc, pacific)
    }

    /** 原始 ID 展示文案。 */
    @Test
    fun profileIdDisplay() {
        assertEquals("微信号/原始ID：wxid_abc", ProfileIdLogic.display("wxid_abc"))
    }

    /** 资料页偏好行标题。 */
    @Test
    fun profileIdTitle() {
        assertEquals("ID：wxid_abc", ProfileIdLogic.title("wxid_abc"))
    }

    /** 语音消息类型判定。 */
    @Test
    fun detectsVoiceType() {
        assertTrue(VoiceForwardLogic.isVoiceType(34))
        assertTrue(VoiceForwardLogic.isVoiceType(0x00010022))
    }

    /** 非语音消息类型判定。 */
    @Test
    fun rejectsOtherVoiceType() {
        assertFalse(VoiceForwardLogic.isVoiceType(1))
        assertFalse(VoiceForwardLogic.isVoiceType(10000))
    }

    /** 空消息不是语音消息。 */
    @Test
    fun rejectsNullVoiceInfo() {
        assertFalse(VoiceForwardLogic.isVoice(null))
    }

    /** ID3 头识别为 MP3。 */
    @Test
    fun detectsId3Mp3() {
        assertTrue(MediaSave.isMp3(byteArrayOf(0x49, 0x44, 0x33)))
    }

    /** MP3 帧头识别为 MP3。 */
    @Test
    fun detectsMp3Frame() {
        assertTrue(MediaSave.isMp3(byteArrayOf(0xFF.toByte(), 0xFB.toByte())))
    }

    /** SILK 头不是 MP3。 */
    @Test
    fun rejectsSilkAsMp3() {
        assertFalse(MediaSave.isMp3("#!SILK_V3".toByteArray()))
    }

    /** 无 ClassLoader 时不解析宿主语音路径。 */
    @Test
    fun resolveByHostWithoutLoader() {
        assertNull(VoicePathSupport.resolveByHost(null, "voice.amr"))
    }

    /** 空语音路径不解析源文件。 */
    @Test
    fun resolveSourceWithEmptyPath() {
        assertNull(VoicePathSupport.resolveSource(null, ""))
    }
}
