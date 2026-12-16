package com.x.feature.wechat

import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import org.junit.Assert.*
import org.junit.Test

class MessageSwipeTest {
    @Test fun `仅启用复读不会自动打开任何方向`() {
        val flags = mutableMapOf(XConfig.KEY_ENABLED to true, XConfig.KEY_REPEAT_MESSAGE to true)
        val config = object : ConfigSource {
            override val origin = "test"
            override fun getBoolean(key: String, default: Boolean) = flags[key] ?: default
            override fun getString(key: String, default: String) = default
        }
        assertFalse(WeChatFeatures.REPEAT_MESSAGE.defaultEnabled)
        assertFalse(SwipeAction.QUOTE.enabled(config))
        assertFalse(SwipeAction.REPEAT.enabled(config))
        flags[XSettings.KEY_SWIPE_QUOTE] = true
        assertTrue(SwipeAction.QUOTE.enabled(config))
        assertFalse(SwipeAction.REPEAT.enabled(config))
        flags[XSettings.KEY_SWIPE_REPEAT] = true
        flags[XSettings.KEY_SWIPE_QUOTE] = false
        assertTrue(SwipeAction.REPEAT.enabled(config))
        assertFalse(SwipeAction.QUOTE.enabled(config))
        flags[XConfig.KEY_REPEAT_MESSAGE] = false
        assertFalse(SwipeAction.REPEAT.enabled(config))
        flags[XConfig.KEY_REPEAT_MESSAGE] = true
        flags[XConfig.KEY_ENABLED] = false
        assertFalse(SwipeAction.REPEAT.enabled(config))
    }

    @Test fun `左右滑手势单独启用且仅在松手达到阈值时触发`() {
        val left = SwipeGesture(true, false)
        assertFalse(left.move(-5f, 1f))
        assertTrue(left.move(-18f, 2f))
        assertEquals(SwipeAction.QUOTE, left.release(-72f, 4f))
        assertFalse(SwipeGesture(true, false).move(92f, 5f))
        assertFalse(SwipeGesture(false, true).move(-92f, 5f))
        val right = SwipeGesture(false, true)
        assertTrue(right.move(15f, 3f))
        assertEquals(SwipeAction.REPEAT, right.release(80f, 10f))
        assertNull(SwipeGesture(true, true).release(90f, 0f))
    }

    @Test fun `滚动折返取消和滑回阈值内不会误发`() {
        val scroll = SwipeGesture(true, true)
        assertFalse(scroll.move(6f, 22f))
        assertFalse(scroll.move(85f, 25f))
        assertNull(scroll.release(86f, 25f))
        for (end in listOf(50f to 2f, 90f to 40f, -90f to 0f)) {
            val swipe = SwipeGesture(true, true)
            swipe.move(85f, 0f)
            assertNull(swipe.release(end.first, end.second))
        }
        val canceled = SwipeGesture(true, true)
        canceled.move(85f, 0f)
        canceled.cancel()
        assertNull(canceled.release(90f, 0f))
    }

    @Test fun dragStartsWithoutJumpAndSoftensAfterThreshold() {
        assertEquals(0f, SwipeGesture.displacement(12f), 0f)
        assertEquals(60f, SwipeGesture.displacement(72f), 0f)
        var last = 0f
        for (dx in 13..500) {
            val travel = SwipeGesture.displacement(dx.toFloat())
            assertEquals(-travel, SwipeGesture.displacement(-dx.toFloat()), 0f)
            assertTrue(travel > last && travel <= last + 1f && travel < 88f)
            last = travel
        }
    }

    private class Message

    private open class Footer {
        fun typedQuote(name: String, localId: Long, raw: Message) = nativeQuote(name, localId, raw)

        var id = 0L
        var talker = ""
        var message: Any? = null
        fun nativeQuote(name: String, localId: Long, extra: Any?) {
            talker = name
            id = localId
            message = extra
        }
    }

    private class DirectFooter : Footer() {
        fun setLastQuoteMsgInfo(raw: Any) { message = raw }
        fun setLastQuoteMsgId(value: Long) { id = value }
    }

    @Test fun `原生引用使用会话和本地消息号或完整的旧版接口`() {
        val raw = Message()
        val info = ChatBinding.MessageInfo(123, 1, 0, "friend", "hello", null, 77L, raw, 88L)
        val modern = Footer()
        assertTrue(NativeQuote.apply(modern, info, Footer::class.java.declaredMethods.single { it.name == "nativeQuote" }))
        assertEquals("friend", modern.talker)
        assertEquals(77L, modern.id)
        assertNull(modern.message)
        val typed = Footer::class.java.declaredMethods.single { it.name == "typedQuote" }
        assertTrue(NativeQuote.apply(modern, info, typed))
        assertSame(raw, modern.message)
        val direct = DirectFooter()
        val native = Footer::class.java.declaredMethods.single { it.name == "nativeQuote" }
        assertTrue(NativeQuote.apply(direct, info, native))
        assertSame(raw, direct.message)
        assertEquals(77L, direct.id)
        assertEquals("", direct.talker)
        val old = DirectFooter()
        assertTrue(NativeQuote.apply(old, info, null))
        assertSame(raw, old.message)
        assertEquals(77L, old.id)
        assertFalse(NativeQuote.apply(Any(), info, null))
    }
}
