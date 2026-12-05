package com.x.feature.wechat

import com.tencent.mm.plugin.luckymoney.model.PacketFixture
import com.x.config.XConfig
import com.x.feature.FeatureManager
import com.x.feature.FeatureRegistry
import com.x.feature.wechat.WeChatFeatures
import com.x.rule.AnchorRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

private class VoiceFixture {

    fun duration(): Long = 0L

    fun withParam(value: Int): Long = 0L

    fun wrongReturn(): Int = 0

    companion object {

        @JvmStatic
        fun staticDuration(): Long = 0L
    }
}

private abstract class AbstractVoiceFixture {

    abstract fun abstractDuration(): Long
}

private class ScanFixture {

    fun handler(
            a: android.app.Activity, b: String, c: Int, d: Int, e: Int, f: String,
            g: Int, h: Int, i: Any, j: Any, k: Any, l: Boolean, m: Int, n: Boolean,
            o: Any, p: Any
    ) {}

    fun foreign(
            a: Any, b: String, c: Int, d: Int, e: Int, f: String,
            g: Int, h: Int, i: Any, j: Any, k: Any, l: Boolean, m: Int, n: Boolean,
            o: Any, p: Any
    ) {}

    fun short(a: android.app.Activity, b: String, c: Int) {}
}

private fun voice(name: String, vararg params: Class<*>): Method =
        VoiceFixture::class.java.getDeclaredMethod(name, *params)

private fun ScanFixture.declared(name: String): Method =
        ScanFixture::class.java.declaredMethods.first { it.name == name }

/** 第二批微信功能移植逻辑单测。 */
class T23FeatureBatchTest {

    /** 无参 long 实例方法通过校验。 */
    @Test
    fun acceptsNoArgLongInstanceMethod() {
        assertTrue(VoiceDurationSignature.matches(voice("duration")))
    }

    /** 带参方法不通过。 */
    @Test
    fun rejectsParameterizedMethod() {
        assertFalse(VoiceDurationSignature.matches(voice("withParam", java.lang.Integer.TYPE)))
    }

    /** 非 long 返回不通过。 */
    @Test
    fun rejectsIntReturn() {
        assertFalse(VoiceDurationSignature.matches(voice("wrongReturn")))
    }

    /** 静态方法不通过。 */
    @Test
    fun rejectsStaticMethod() {
        assertFalse(VoiceDurationSignature.matches(voice("staticDuration")))
    }

    /** 抽象方法不通过。 */
    @Test
    fun rejectsAbstractMethod() {
        val method = AbstractVoiceFixture::class.java.getDeclaredMethod("abstractDuration")
        assertFalse(VoiceDurationSignature.matches(method))
    }

    /** 正常毫秒数原样返回。 */
    @Test
    fun parseMsKeepsNormalValue() {
        assertEquals(25000L, VoiceDurationSignature.parseMs("25000"))
    }

    /** 空串回落默认值。 */
    @Test
    fun parseMsFallsBackForBlank() {
        assertEquals(XConfig.DEFAULT_FAKE_VOICE_DURATION_MS.toLong(), VoiceDurationSignature.parseMs("  "))
    }

    /** 非法输入回落默认值。 */
    @Test
    fun parseMsFallsBackForInvalid() {
        assertEquals(XConfig.DEFAULT_FAKE_VOICE_DURATION_MS.toLong(), VoiceDurationSignature.parseMs("abc"))
    }

    /** 低于下限夹到下界。 */
    @Test
    fun parseMsClampsLow() {
        assertEquals(1000L, VoiceDurationSignature.parseMs("10"))
    }

    /** 高于上限夹到上界。 */
    @Test
    fun parseMsClampsHigh() {
        assertEquals(60000L, VoiceDurationSignature.parseMs("999999"))
    }

    /** 方法描述带类名与形状。 */
    @Test
    fun voiceDescribeIncludesShape() {
        assertEquals(
                "com.x.feature.wechat.VoiceFixture#duration(0)long",
                com.x.core.MethodDescriptor.describe(voice("duration"))
        )
    }

    /** 相册来源改写为相机。 */
    @Test
    fun rewritesAlbumSource() {
        val args = arrayOfNulls<Any>(15)
        args[2] = 1
        args[3] = 34
        assertTrue(ScanArgs.patch(args))
        assertEquals(0, args[2] as Int)
        assertEquals(4, args[3] as Int)
    }

    /** 长按识图来源改写为相机。 */
    @Test
    fun rewritesLongPressSource() {
        val args = arrayOfNulls<Any>(15)
        args[2] = 4
        args[3] = 37
        assertTrue(ScanArgs.patch(args))
        assertEquals(0, args[2] as Int)
        assertEquals(4, args[3] as Int)
    }

    /** 其它来源保持原样。 */
    @Test
    fun keepsOtherSources() {
        val args = arrayOfNulls<Any>(15)
        args[2] = 2
        args[3] = 34
        assertFalse(ScanArgs.patch(args))
    }

    /** 参数不足时不改写。 */
    @Test
    fun rejectsShortArray() {
        assertFalse(ScanArgs.patch(arrayOfNulls<Any>(4)))
    }

    /** 16 参重载回退到第二套位置约定。 */
    @Test
    fun rewrites16ParamLayoutFallback() {
        val args = arrayOfNulls<Any>(16)
        args[2] = 1
        args[3] = 34
        assertTrue(ScanArgs.patch(args))
        assertEquals(0, args[2] as Int)
        assertEquals(4, args[3] as Int)
    }

    /** 首参 Activity、次参 String 的 16 参 void 方法通过校验。 */
    @Test
    fun acceptsActivityStringHandler() {
        assertTrue(ScanHandlerSignature.matches(ScanFixture().declared("handler")))
    }

    /** 首参不是 Activity 时不通过。 */
    @Test
    fun rejectsForeignFirstParam() {
        assertFalse(ScanHandlerSignature.matches(ScanFixture().declared("foreign")))
    }

    /** 参数个数不足时不通过。 */
    @Test
    fun rejectsTooShortMethod() {
        assertFalse(ScanHandlerSignature.matches(ScanFixture().declared("short")))
    }

    /** Activity 类型识别。 */
    @Test
    fun isActivityRecognizesActivity() {
        assertTrue(ScanHandlerSignature.isActivity(android.app.Activity::class.java))
    }

    /** 非 Activity 类型不识别。 */
    @Test
    fun isActivityRejectsObject() {
        assertFalse(ScanHandlerSignature.isActivity(Any::class.java))
    }

    /** 红包网络回调形状通过校验。 */
    @Test
    fun isNetEndAcceptsJsonCallback() {
        val method = PacketFixture::class.java.getDeclaredMethod(
                "onGYNetEnd", java.lang.Integer.TYPE, String::class.java,
                org.json.JSONObject::class.java
        )
        assertTrue(RedPacketSignature.isNetEnd(method))
    }

    /** 第三参不是 JSONObject 时不通过。 */
    @Test
    fun isNetEndRejectsObjectCallback() {
        val method = PacketFixture::class.java.getDeclaredMethod(
                "wrongNetEnd", java.lang.Integer.TYPE, String::class.java, Any::class.java
        )
        assertFalse(RedPacketSignature.isNetEnd(method))
    }

    /** 红包包内的时间格式化方法通过校验。 */
    @Test
    fun isTimeFormatterAcceptsLuckyMoneyMethod() {
        val method = PacketFixture::class.java.getDeclaredMethod(
                "format", android.content.Context::class.java, java.lang.Long.TYPE
        )
        assertTrue(RedPacketSignature.isTimeFormatter(method))
    }

    /** 第二参不是 long 时不通过。 */
    @Test
    fun isTimeFormatterRejectsWrongParam() {
        val method = PacketFixture::class.java.getDeclaredMethod(
                "wrongFormat", android.content.Context::class.java, java.lang.Integer.TYPE
        )
        assertFalse(RedPacketSignature.isTimeFormatter(method))
    }

    /** 分转元保留两位。 */
    @Test
    fun yuanFormatsFen() {
        assertEquals("123.45", RedPacketText.yuan(12345L))
        assertEquals("0.05", RedPacketText.yuan(5L))
        assertEquals("0.00", RedPacketText.yuan(0L))
    }

    /** 负数分转元。 */
    @Test
    fun yuanHandlesNegative() {
        assertEquals("-5.00", RedPacketText.yuan(-500L))
    }

    /** HH:mm 结果补上秒。 */
    @Test
    fun appendSecondsAppendsSeconds() {
        assertEquals("12:34:56", RedPacketText.appendSeconds("12:34", listOf(Any(), 56000L)))
    }

    /** 其它格式原样返回。 */
    @Test
    fun appendSecondsKeepsOtherFormats() {
        assertEquals("12:34:56", RedPacketText.appendSeconds("12:34:56", listOf(Any(), 56000L)))
        assertEquals(" yesterday ", RedPacketText.appendSeconds(" yesterday ", emptyList<Any>()))
    }

    /** 功能侧配置键与 UI 功能清单一致。 */
    @Test
    fun configKeysMatchUiFeatures() {
        assertEquals(WeChatFeatures.FAKE_VOICE_DURATION.configKey, XConfig.KEY_FAKE_VOICE_DURATION)
        assertEquals(WeChatFeatures.REMOVE_MOMENTS_ADS.configKey, XConfig.KEY_REMOVE_MOMENTS_ADS)
        assertEquals(WeChatFeatures.FAKE_SCAN_CAMERA.configKey, XConfig.KEY_FAKE_SCAN_CAMERA)
        assertEquals(WeChatFeatures.RED_PACKET_DETAILS.configKey, XConfig.KEY_RED_PACKET_DETAILS)
    }

    /** 新功能默认关闭且不误标宿主接口依赖。 */
    @Test
    fun newFeaturesDefaultOffWithoutHostApis() {
        assertFalse(XConfig.DEFAULT_FAKE_VOICE_DURATION)
        assertFalse(XConfig.DEFAULT_REMOVE_MOMENTS_ADS)
        assertFalse(XConfig.DEFAULT_FAKE_SCAN_CAMERA)
        assertFalse(XConfig.DEFAULT_RED_PACKET_DETAILS)
        assertFalse(WeChatFeatures.FAKE_VOICE_DURATION.requiresHostApis)
        assertFalse(WeChatFeatures.REMOVE_MOMENTS_ADS.requiresHostApis)
        assertFalse(WeChatFeatures.FAKE_SCAN_CAMERA.requiresHostApis)
        assertFalse(WeChatFeatures.RED_PACKET_DETAILS.requiresHostApis)
    }

    /** 缺失锚点判断兼容多值目标表。 */
    @Test
    fun missingTargetsAcceptsListMap() {
        val spec = FeatureRegistry.find("fake_voice_duration")!!
        val method = voice("duration")
        assertEquals(
                listOf("voice_recorder_duration"),
                FeatureManager.missingTargets(spec, emptyMap<String, List<Method>>())
        )
        assertTrue(
                FeatureManager.missingTargets(
                        spec, mapOf("voice_recorder_duration" to listOf(method))
                ).isEmpty()
        )
    }

    /** 类锚点规则可用且带方法名过滤。 */
    @Test
    fun classStringsRuleIsUsable() {
        val rule = AnchorRule(
                id = "voice_recorder_duration",
                classStrings = listOf("Stop file success: "),
                paramCount = 0,
                returnType = "long"
        )
        assertTrue(rule.usable())
        assertTrue(rule.strings.isEmpty())
        assertEquals(listOf("Stop file success: "), rule.classStrings)
        assertFalse(AnchorRule(id = "empty").usable())
    }

    /** 多结果规则带 all 标志。 */
    @Test
    fun allRuleFlag() {
        val rule = AnchorRule(
                id = "scan_camera_handler",
                strings = listOf("MicroMsg.QBarStringHandler", "key_offline_scan_show_tips"),
                exactStrings = true,
                returnType = "void",
                all = true
        )
        assertTrue(rule.all)
        assertTrue(rule.usable())
        assertFalse(AnchorRule(id = "single", strings = listOf("a")).all)
    }

    /** 方法名过滤字段。 */
    @Test
    fun methodNameRuleFlag() {
        val rule = AnchorRule(
                id = "red_packet_open",
                classStrings = listOf("openwxhb"),
                methodName = "onGYNetEnd"
        )
        assertEquals("onGYNetEnd", rule.methodName)
        assertTrue(rule.usable())
    }

}
