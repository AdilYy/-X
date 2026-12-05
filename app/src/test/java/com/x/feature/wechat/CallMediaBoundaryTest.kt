package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class CallMediaBoundaryTest {
    companion object {
        @JvmStatic fun voice(context: android.content.Context): Boolean = true
        @JvmStatic fun unrelated(context: android.content.Context, enabled: Boolean): Boolean = enabled
        @JvmStatic fun noContext(): Boolean = true
        @JvmStatic fun phoneState(): Boolean = true
        @JvmStatic fun phoneWithContext(context: android.content.Context): Boolean = true
    }
    fun instanceNoContext(): Boolean = true

    class EventResult { var occupied = true; var camera = true }
    open class Event { var values = EventResult(); fun dispatch(): Boolean = true }
    class AmbiguousEvent : Event() { fun another(): Boolean = true }
    class PrimitiveEvent { var values = 1 }

    @Test fun `开启后所有占用判定都放行`() {
        assertTrue(CallMediaLogic.shouldBypass(true))
        CallMediaLogic.withVoiceWindow { assertTrue(CallMediaLogic.shouldBypass(true)) }
        assertTrue(CallMediaLogic.shouldBypass(true))
    }

    @Test fun `未启用时保持宿主占用判断`() {
        assertFalse(CallMediaLogic.shouldBypass(false))
        CallMediaLogic.withVoiceWindow { assertFalse(CallMediaLogic.shouldBypass(false)) }
    }

    @Test fun `语音入口标记只影响日志`() {
        assertFalse(CallMediaLogic.inVoiceWindow())
        CallMediaLogic.withVoiceWindow { assertTrue(CallMediaLogic.inVoiceWindow()) }
        assertFalse(CallMediaLogic.inVoiceWindow())
    }

    @Test fun `只接管带Context的精确占用方法签名`() {
        val methods = CallMediaBoundaryTest::class.java.declaredMethods.associateBy { it.name }
        assertTrue(CallMediaLogic.isOccupyMethod(methods.getValue("voice")))
        assertFalse(CallMediaLogic.isOccupyMethod(methods.getValue("unrelated")))
        assertFalse(CallMediaLogic.isOccupyMethod(methods.getValue("noContext")))
    }

    @Test fun `系统电话状态目标只接受无参静态布尔方法`() {
        val methods = CallMediaBoundaryTest::class.java.declaredMethods.associateBy { it.name }
        assertTrue(CallMediaLogic.isPhoneMethod(methods.getValue("phoneState")))
        assertFalse(CallMediaLogic.isPhoneMethod(methods.getValue("phoneWithContext")))
        assertFalse(CallMediaLogic.isPhoneMethod(methods.getValue("instanceNoContext")))
    }

    @Test fun `通话事件仅在派发和结果容器形状唯一时接受`() {
        assertNotNull(CallMediaLogic.eventDispatch(Event::class.java))
        assertNotNull(CallMediaLogic.eventResult(Event::class.java))
        assertNull(CallMediaLogic.eventDispatch(AmbiguousEvent::class.java))
        assertNull(CallMediaLogic.eventResult(PrimitiveEvent::class.java))
    }
}
