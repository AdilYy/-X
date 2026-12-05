package com.x.feature

import com.x.config.XConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val NOW = 1700000000L

/** 撤回提示文案渲染单测。 */
class NoticeRendererTest {

    /** 默认模板渲染出撤回者与被撤回内容。 */
    @Test
    fun rendersDefaultTemplate() {
        val text = NoticeRenderer.render(
                XConfig.DEFAULT_ANTI_REVOKE_NOTICE_TEXT, "你", "[消息]", NOW, NOW, "HH:mm:ss"
        )
        assertEquals("你撤回了一条消息:[消息]", text)
    }

    /** 所有占位符都能替换。 */
    @Test
    fun replacesEveryPlaceholder() {
        val text = NoticeRenderer.render(
                "{name}|{content}|{sendTime}|{recallTime}",
                "你", "正文", NOW, NOW, "yyyy"
        )
        val year = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date(NOW * 1000L))
        assertEquals("你|正文|$year|$year", text)
    }

    /** 空模板回退到默认文案。 */
    @Test
    fun emptyTemplateFallsBackToDefault() {
        val text = NoticeRenderer.render("", "你", "[消息]", NOW, NOW, "HH:mm:ss")
        assertTrue(text.contains("撤回了一条消息"))
    }

    /** 空时间格式回退默认格式。 */
    @Test
    fun emptyTimeFormatFallsBack() {
        val expected = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(NOW * 1000L))
        assertEquals(expected, NoticeRenderer.formatTime("", NOW))
    }

    /** 非法时间格式回退默认格式。 */
    @Test
    fun invalidTimeFormatFallsBack() {
        val expected = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(NOW * 1000L))
        assertEquals(expected, NoticeRenderer.formatTime("'unclosed", NOW))
    }

    /** 时间小于等于零返回空。 */
    @Test
    fun nonPositiveTimeIsEmpty() {
        assertEquals("", NoticeRenderer.formatTime("HH:mm:ss", 0L))
        assertEquals("", NoticeRenderer.formatTime("HH:mm:ss", -1L))
    }

    /** XML 内容只报体积。 */
    @Test
    fun briefHidesXml() {
        val xml = "<sysmsg><aeskey>secret</aeskey></sysmsg>"
        val brief = NoticeRenderer.brief(xml)
        assertTrue(brief.startsWith("XML "))
        assertTrue(!brief.contains("secret"))
    }

    /** 纯文本超长时截断。 */
    @Test
    fun briefTruncatesPlainText() {
        val brief = NoticeRenderer.brief("a".repeat(60))
        assertTrue(brief.contains("…"))
        assertTrue(brief.startsWith("长度 60"))
    }

    /** 空内容摘要。 */
    @Test
    fun briefOfEmpty() {
        assertEquals("空", NoticeRenderer.brief(""))
    }

}
