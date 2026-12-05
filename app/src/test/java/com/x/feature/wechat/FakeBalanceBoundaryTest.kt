package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class FakeBalanceBoundaryTest {
    private class TickerShape {
        fun setText(value: String) = Unit
        fun d(value: String, animated: Boolean) = Unit
        fun wrong(value: CharSequence, animated: Boolean) = Unit
        companion object {
            @JvmStatic fun static(value: String, animated: Boolean) = Unit
        }
    }

    @Test fun `只认明确的零钱余额标签`() {
        assertTrue(FakeBalanceLogic.balanceLabel("零钱") == true)
        assertTrue(FakeBalanceLogic.balanceLabel("钱包余额") == true)
        assertTrue(FakeBalanceLogic.balanceLabel("零钱余额") == true)
        assertTrue(FakeBalanceLogic.balanceLabel("零钱（元）") == true)
        assertNull(FakeBalanceLogic.balanceLabel("¥1,000.00"))
        assertNull(FakeBalanceLogic.balanceLabel("支付服务"))
    }

    @Test fun `零钱通和商户余额明确排除`() {
        assertFalse(FakeBalanceLogic.balanceLabel("零钱通")!!)
        assertFalse(FakeBalanceLogic.balanceLabel("经营账户余额")!!)
        assertFalse(FakeBalanceLogic.balanceLabel("商户余额")!!)
        assertFalse(FakeBalanceLogic.balanceLabel("零钱通余额")!!)
    }

    @Test fun `空标签保持未知`() {
        assertNull(FakeBalanceLogic.balanceLabel(null))
        assertNull(FakeBalanceLogic.balanceLabel(""))
    }

    @Test fun `最近的零钱标签优先于更远的其它账户标签`() {
        assertEquals(true, FakeBalanceLogic.nearestBalanceLabel(listOf("零钱" to 1, "零钱通" to 4)))
        assertEquals(false, FakeBalanceLogic.nearestBalanceLabel(listOf("零钱通" to 1, "零钱" to 4)))
        assertEquals(false, FakeBalanceLogic.nearestBalanceLabel(listOf("零钱" to 2, "零钱通" to 2)))
        assertEquals(true, FakeBalanceLogic.nearestBalanceLabel(listOf("零钱金额" to 1)))
        assertNull(FakeBalanceLogic.nearestBalanceLabel(listOf("支付服务" to 1)))
    }

    @Test fun `兜底文案超出层数就不认`() {
        assertNull(FakeBalanceLogic.nearestBalanceLabel(listOf("零钱" to 5)))
        assertEquals(true, FakeBalanceLogic.nearestBalanceLabel(listOf("零钱" to 4)))
    }

    @Test fun `零钱通与理财通文案一律不算零钱`() {
        assertEquals(false, FakeBalanceLogic.balanceLabel("零钱通"))
        assertEquals(false, FakeBalanceLogic.balanceLabel("零钱通余额"))
        assertEquals(false, FakeBalanceLogic.balanceLabel("理财通"))
        assertEquals(false, FakeBalanceLogic.balanceLabel("经营账户"))
        assertEquals(true, FakeBalanceLogic.balanceLabel("零钱"))
    }

    @Test fun `标签与金额按视觉位置认`() {
        // 同行左右并排：金额 60~100 行、400~700 列，标签在左侧且水平有重叠
        assertTrue(FakeBalanceLogic.sameRowGeometrically(
                60, 100, 400, 700, 62, 98, 300, 450, 20
        ))
        // 标签在金额正下方但不同排：只认同一行，上下紧邻不再算
        assertFalse(FakeBalanceLogic.sameRowGeometrically(
                60, 100, 400, 700, 120, 140, 500, 600, 20
        ))
        // 标签在金额上方隔了 300px，不属于这一块
        assertFalse(FakeBalanceLogic.sameRowGeometrically(
                60, 100, 400, 700, -260, -240, 500, 600, 20
        ))
        // 水平完全错开：标签在屏幕最左，金额在右侧且相距远超容差
        assertFalse(FakeBalanceLogic.sameRowGeometrically(
                60, 100, 900, 1000, 62, 98, 100, 160, 20
        ))
        // 容差为 0 视为无效输入
        assertFalse(FakeBalanceLogic.sameRowGeometrically(
                60, 100, 400, 700, 62, 98, 300, 360, 0
        ))
    }

    @Test fun `钱包首页的零钱行用钱包当锚点`() {
        assertTrue(FakeBalanceLogic.walletLabel("钱包"))
        assertTrue(FakeBalanceLogic.walletLabel("我的钱包"))
        assertFalse(FakeBalanceLogic.walletLabel("钱包余额"))
        assertFalse(FakeBalanceLogic.walletLabel("收付款"))
        assertTrue(FakeBalanceLogic.walletPage("com.tencent.mm.plugin.mall.ui.MallIndexUIv2"))
        assertFalse(FakeBalanceLogic.walletPage("com.tencent.mm.framework.app.UIPageFragmentActivity"))
    }

    @Test fun `标签锚定只接受同一行容器内的金额`() {
        assertTrue(FakeBalanceLogic.sameRow(1))
        assertTrue(FakeBalanceLogic.sameRow(6))
        assertFalse(FakeBalanceLogic.sameRow(7))
        assertFalse(FakeBalanceLogic.sameRow(12))
    }

    @Test fun `标签锚定沿用相同的文案与排除规则`() {
        assertEquals(true, FakeBalanceLogic.balanceLabel("零钱"))
        assertEquals(false, FakeBalanceLogic.balanceLabel("零钱通"))
        assertNull(FakeBalanceLogic.balanceLabel("支付"))
    }

    @Test fun `Ticker双参金额入口按签名识别且不接管静态或宽类型方法`() {
        val type = TickerShape::class.java
        val animated = type.getDeclaredMethod("d", String::class.java, Boolean::class.javaPrimitiveType)
        val wrongType = type.getDeclaredMethod("wrong", CharSequence::class.java, Boolean::class.javaPrimitiveType)
        val static = type.getDeclaredMethod("static", String::class.java, Boolean::class.javaPrimitiveType)
        assertTrue(FakeBalanceLogic.isAnimatedTickerSetter(animated))
        assertFalse(FakeBalanceLogic.isAnimatedTickerSetter(wrongType))
        assertFalse(FakeBalanceLogic.isAnimatedTickerSetter(static))
    }
}
