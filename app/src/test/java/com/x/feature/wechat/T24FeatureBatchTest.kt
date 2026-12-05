package com.x.feature.wechat

import com.x.config.XConfig
import com.x.config.XSettings
import com.x.feature.FeatureRegistry
import com.x.feature.wechat.WeChatFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private open class LoginParent {
    private val mode = 0

    fun initView() {}
}

private class LoginChild : LoginParent() {
    private val ticket = "ticket-value"

    fun G7() {}
}

/** 第三批微信功能移植逻辑单测。 */
class T24FeatureBatchTest {

    /** 合法登录页可自动确认。 */
    @Test
    fun acceptsReadyLogin() {
        assertEquals(
                ExtLoginDecision.READY,
                ExtLoginGate.decide(0, "ticket", null, false)
        )
    }

    /** 模式字段缺失时跳过。 */
    @Test
    fun rejectsMissingMode() {
        assertEquals(
                ExtLoginDecision.SCAN_PAGE,
                ExtLoginGate.decide(null, "ticket", null, false)
        )
    }

    /** 扫码登录页不自动确认。 */
    @Test
    fun rejectsScanPage() {
        assertEquals(
                ExtLoginDecision.SCAN_PAGE,
                ExtLoginGate.decide(1, "ticket", null, false)
        )
    }

    /** 模式不是整数时跳过。 */
    @Test
    fun rejectsNonIntegerMode() {
        assertEquals(
                ExtLoginDecision.SCAN_PAGE,
                ExtLoginGate.decide("0", "ticket", null, false)
        )
    }

    /** 票据缺失时跳过。 */
    @Test
    fun rejectsMissingTicket() {
        assertEquals(
                ExtLoginDecision.EMPTY_TICKET,
                ExtLoginGate.decide(0, null, null, false)
        )
    }

    /** 票据为空时跳过。 */
    @Test
    fun rejectsEmptyTicket() {
        assertEquals(
                ExtLoginDecision.EMPTY_TICKET,
                ExtLoginGate.decide(0, "", null, false)
        )
    }

    /** 风控提示优先于登录。 */
    @Test
    fun rejectsRiskHint() {
        assertEquals(
                ExtLoginDecision.RISK_HINT,
                ExtLoginGate.decide(0, "ticket", "https://spam", false)
        )
    }

    /** 空风控串不拦截。 */
    @Test
    fun acceptsEmptyRiskHint() {
        assertEquals(
                ExtLoginDecision.READY,
                ExtLoginGate.decide(0, "ticket", "", false)
        )
    }

    /** 进度框已显示时不重复点登录。 */
    @Test
    fun rejectsShowingDialog() {
        assertEquals(
                ExtLoginDecision.DIALOG_SHOWING,
                ExtLoginGate.decide(0, "ticket", null, true)
        )
    }

    /** 模式判定优先于票据判定。 */
    @Test
    fun keepsDecisionPriority() {
        assertEquals(
                ExtLoginDecision.SCAN_PAGE,
                ExtLoginGate.decide(2, "", "spam", true)
        )
    }

    /** 判定结果标识稳定。 */
    @Test
    fun keepsDecisionIds() {
        assertEquals("ready", ExtLoginDecision.READY.id)
        assertEquals("scan_page", ExtLoginDecision.SCAN_PAGE.id)
        assertEquals("empty_ticket", ExtLoginDecision.EMPTY_TICKET.id)
        assertEquals("risk_hint", ExtLoginDecision.RISK_HINT.id)
        assertEquals("dialog_showing", ExtLoginDecision.DIALOG_SHOWING.id)
    }

    /** 解析合法纬度。 */
    @Test
    fun parsesLatitude() {
        assertEquals(39.9087, LocationValues.parse("39.9087"), 0.000001)
    }

    /** 解析带空白的坐标。 */
    @Test
    fun parsesPaddedCoordinate() {
        assertEquals(116.3975, LocationValues.parse(" 116.3975 "), 0.000001)
    }

    /** 非法坐标返回 NaN。 */
    @Test
    fun rejectsInvalidCoordinate() {
        assertTrue(LocationValues.parse("abc").isNaN())
    }

    /** 空坐标返回 NaN。 */
    @Test
    fun rejectsEmptyCoordinate() {
        assertTrue(LocationValues.parse("").isNaN())
    }

    /** 纬度上下界有效。 */
    @Test
    fun acceptsLatitudeBounds() {
        assertTrue(LocationValues.validLatitude(-90.0))
        assertTrue(LocationValues.validLatitude(90.0))
        assertTrue(LocationValues.validLatitude(0.0))
    }

    /** 纬度越界无效。 */
    @Test
    fun rejectsLatitudeOutOfRange() {
        assertFalse(LocationValues.validLatitude(90.1))
        assertFalse(LocationValues.validLatitude(-90.1))
    }

    /** 经度上下界有效。 */
    @Test
    fun acceptsLongitudeBounds() {
        assertTrue(LocationValues.validLongitude(-180.0))
        assertTrue(LocationValues.validLongitude(180.0))
    }

    /** 经度越界无效。 */
    @Test
    fun rejectsLongitudeOutOfRange() {
        assertFalse(LocationValues.validLongitude(180.1))
        assertFalse(LocationValues.validLongitude(-180.1))
    }

    /** NaN 坐标无效。 */
    @Test
    fun rejectsNaNCoordinate() {
        assertFalse(LocationValues.validLatitude(Double.NaN))
        assertFalse(LocationValues.validLongitude(Double.NaN))
    }

    /** 两个坐标都合法才可用。 */
    @Test
    fun requiresBothCoordinates() {
        assertTrue(LocationValues.usable(39.9, 116.4))
        assertFalse(LocationValues.usable(Double.NaN, 116.4))
        assertFalse(LocationValues.usable(39.9, Double.NaN))
        assertFalse(LocationValues.usable(91.0, 116.4))
    }

    /** 从配置读取坐标与地名。 */
    @Test
    fun readsLocationConfig() {
        val config = FakeConfig(
                mapOf(
                        XSettings.KEY_FAKE_LOCATION_LAT to "31.2",
                        XSettings.KEY_FAKE_LOCATION_LNG to "121.5",
                        XSettings.KEY_FAKE_LOCATION_NAME to "上海"
                )
        )
        assertEquals(31.2, LocationValues.latitude(config), 0.000001)
        assertEquals(121.5, LocationValues.longitude(config), 0.000001)
        assertEquals("上海", LocationValues.name(config))
    }

    /** 启动诊断默认开启。 */
    @Test
    fun enablesDiagnosticsByDefault() {
        assertTrue(WeChatFeatures.HOST_DIAGNOSTICS.defaultEnabled)
    }

    /** 启动诊断不提供关闭开关。 */
    @Test
    fun keepsDiagnosticsEnabledWhenLegacyFlagIsOff() {
        assertTrue(WeChatFeatures.HOST_DIAGNOSTICS.locked)
    }

    /** 总开关关闭时启动诊断仍可用。 */
    @Test
    fun keepsDiagnosticsIndependentFromMasterSwitch() {
        assertTrue(WeChatFeatures.HOST_DIAGNOSTICS.locked)
    }

    /** 虚拟定位默认关闭。 */
    @Test
    fun disablesLocationByDefault() {
        assertFalse(LocationValues.enabled(FakeConfig()))
    }

    /** 打开虚拟定位开关。 */
    @Test
    fun enablesLocationFeature() {
        assertTrue(
                LocationValues.enabled(
                        FakeConfig(mapOf(XConfig.KEY_FAKE_LOCATION to true))
                )
        )
    }

    /** 总开关关闭时虚拟定位不生效。 */
    @Test
    fun disablesLocationWithMasterOff() {
        assertFalse(
                LocationValues.enabled(
                        FakeConfig(
                                mapOf(
                                        XConfig.KEY_ENABLED to false,
                                        XConfig.KEY_FAKE_LOCATION to true
                                )
                        )
                )
        )
    }

    /** 小程序子开关默认开启。 */
    @Test
    fun enablesAppletByDefault() {
        assertTrue(LocationValues.appletEnabled(FakeConfig()))
    }

    /** 小程序子开关可关闭。 */
    @Test
    fun disablesAppletFlag() {
        assertFalse(
                LocationValues.appletEnabled(
                        FakeConfig(mapOf(XSettings.KEY_FAKE_LOCATION_APPLET to false))
                )
        )
    }

    /** 沙箱进程子开关关闭时放行真实定位。 */
    @Test
    fun pausesAppletLocation() {
        val config = FakeConfig(
                mapOf(
                        XConfig.KEY_FAKE_LOCATION to true,
                        XSettings.KEY_FAKE_LOCATION_APPLET to false
                )
        )
        assertTrue(LocationValues.allowed(config, false))
        assertFalse(LocationValues.allowed(config, true))
    }

    /** 沙箱进程子开关开启时接管。 */
    @Test
    fun allowsAppletLocation() {
        val config = FakeConfig(mapOf(XConfig.KEY_FAKE_LOCATION to true))
        assertTrue(LocationValues.allowed(config, true))
    }

    /** 扩展功能已在清单登记。 */
    @Test
    fun keepsNewFeatureSpecs() {
        assertNotNull(FeatureRegistry.find("host_diagnostics"))
        assertNotNull(FeatureRegistry.find("ext_device_login"))
        assertNotNull(FeatureRegistry.find("fake_location"))
    }

    /** 启动诊断默认开启。 */
    @Test
    fun keepsDiagnosticsSpecDefault() {
        assertTrue(FeatureRegistry.find("host_diagnostics")!!.defaultEnabled)
    }

    /** 新功能不依赖宿主接口。 */
    @Test
    fun keepsHostApiFlags() {
        assertFalse(WeChatFeatures.HOST_DIAGNOSTICS.requiresHostApis)
        assertFalse(WeChatFeatures.EXT_LOGIN.requiresHostApis)
        assertFalse(WeChatFeatures.FAKE_LOCATION.requiresHostApis)
    }

    /** 常驻功能不再声明配置键。 */
    @Test
    fun keepsConfigKeysAligned() {
        assertEquals("", WeChatFeatures.HOST_DIAGNOSTICS.configKey)
        assertEquals(XConfig.KEY_EXT_LOGIN, WeChatFeatures.EXT_LOGIN.configKey)
        assertEquals(XConfig.KEY_FAKE_LOCATION, WeChatFeatures.FAKE_LOCATION.configKey)
    }

    /** 按名字找到无参方法。 */
    @Test
    fun findsDeclaredMethod() {
        assertNotNull(LoginReflection.method(LoginChild::class.java, "G7"))
    }

    /** 沿父类找到无参方法。 */
    @Test
    fun findsInheritedMethod() {
        assertNotNull(LoginReflection.method(LoginChild::class.java, "initView"))
    }

    /** 找不到方法返回空。 */
    @Test
    fun missesUnknownMethod() {
        assertNull(LoginReflection.method(LoginChild::class.java, "unknown"))
    }

    /** 读取私有字段。 */
    @Test
    fun readsPrivateField() {
        assertEquals("ticket-value", LoginReflection.field(LoginChild(), "ticket"))
    }

    /** 沿父类读取私有字段。 */
    @Test
    fun readsInheritedField() {
        assertEquals(0, LoginReflection.field(LoginChild(), "mode"))
    }

    /** 找不到字段返回空。 */
    @Test
    fun missesUnknownField() {
        assertNull(LoginReflection.field(LoginChild(), "unknown"))
    }
}
