package com.x.feature.wechat

import com.tencent.mm.ui.chatting.component.AbstractTypingFixture
import com.tencent.mm.ui.chatting.component.TypingFixture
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

private class ForeignFixture {

    fun sendTyping(state: Int) {}
}

private fun fixture(name: String, vararg params: Class<*>): Method =
        TypingFixture::class.java.getDeclaredMethod(name, *params)

/** 正在输入上报拦截移植逻辑单测。 */
class TypingReportBlockTest {

    /** 会话组件里的 void xxx(int) 实例方法通过校验。 */
    @Test
    fun acceptsVoidIntInstanceMethod() {
        assertTrue(TypingReportSignature.matches(fixture("sendTyping", java.lang.Integer.TYPE)))
    }

    /** 参数不是 int 时不通过。 */
    @Test
    fun rejectsLongParameter() {
        assertFalse(TypingReportSignature.matches(fixture("wrongParam", java.lang.Long.TYPE)))
    }

    /** 返回值不是 void 时不通过。 */
    @Test
    fun rejectsNonVoidReturn() {
        assertFalse(TypingReportSignature.matches(fixture("wrongReturn", java.lang.Integer.TYPE)))
    }

    /** 无参方法不通过。 */
    @Test
    fun rejectsNoParameter() {
        assertFalse(TypingReportSignature.matches(fixture("noParam")))
    }

    /** 双参方法不通过。 */
    @Test
    fun rejectsTwoParameters() {
        assertFalse(
                TypingReportSignature.matches(
                        fixture("twoParams", java.lang.Integer.TYPE, java.lang.Integer.TYPE)
                )
        )
    }

    /** 静态方法不通过。 */
    @Test
    fun rejectsStaticMethod() {
        assertFalse(TypingReportSignature.matches(fixture("staticTyping", java.lang.Integer.TYPE)))
    }

    /** 抽象方法不通过。 */
    @Test
    fun rejectsAbstractMethod() {
        val method = AbstractTypingFixture::class.java
                .getDeclaredMethod("abstractTyping", java.lang.Integer.TYPE)
        assertFalse(TypingReportSignature.matches(method))
    }

    /** 非会话组件类不通过。 */
    @Test
    fun rejectsForeignClass() {
        val method = ForeignFixture::class.java
                .getDeclaredMethod("sendTyping", java.lang.Integer.TYPE)
        assertFalse(TypingReportSignature.matches(method))
    }

    /** 功能侧配置键与 UI 功能清单一致。 */
    @Test
    fun configKeyMatchesUiFeature() {
        assertEquals(WeChatFeatures.TYPING_REPORT_BLOCK.configKey, XConfig.KEY_TYPING_REPORT_BLOCK)
    }

    /** 功能默认关闭。 */
    @Test
    fun featureDefaultIsOff() {
        assertFalse(XConfig.DEFAULT_TYPING_REPORT_BLOCK)
        assertFalse(WeChatFeatures.TYPING_REPORT_BLOCK.defaultEnabled)
    }

    /** 功能登记了唯一必需锚点。 */
    @Test
    fun registryExposesRequiredTarget() {
        val spec = FeatureRegistry.find("block_typing_report")
        assertEquals("不显示正在输入", spec?.label)
        assertEquals(listOf("block_typing_report"), spec?.requiredTargets)
    }

    /** 锚点缺失时功能被标记降级。 */
    @Test
    fun missingTargetsReported() {
        val spec = FeatureRegistry.find("block_typing_report")!!
        assertEquals(listOf("block_typing_report"), FeatureManager.missingTargets(spec, emptyMap()))
        val hit = fixture("sendTyping", java.lang.Integer.TYPE)
        assertTrue(
                FeatureManager.missingTargets(spec, mapOf("block_typing_report" to hit)).isEmpty()
        )
    }

    /** 规则支持精确字符串匹配开关。 */
    @Test
    fun exactStringsRuleFlag() {
        val rule = AnchorRule(
                id = "block_typing_report",
                strings = listOf("MicroMsg.SignallingComponent", "[doDirectSend] mChattingContext is null!"),
                exactStrings = true,
                paramCount = 1,
                returnType = "void",
                packagePrefix = "Lcom/tencent/mm/ui/chatting/component/"
        )
        assertTrue(rule.exactStrings)
        assertTrue(rule.usable())
        assertFalse(AnchorRule(id = "plain", strings = listOf("a")).exactStrings)
    }
}
