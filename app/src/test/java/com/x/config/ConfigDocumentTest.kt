package com.x.config

import org.junit.Assert.*
import org.junit.Test

class ConfigDocumentTest {
    private fun input(settings: String, host: String = "wechat", version: Int = 2) =
            """{"version":$version,"host":"$host","settings":$settings}""".toByteArray()
    private fun rejected(bytes: ByteArray, host: String = "wechat") =
            assertTrue(runCatching { ConfigDocument.decode(bytes, host) }.isFailure)

    @Test fun `导出只包含当前宿主的用户配置`() {
        val bytes = ConfigDocument.encode(mapOf("module_enabled" to true, "ui_theme" to "dark",
                "tablet_pad_entries" to "cache", "diag_status" to "ready", XConfig.KEY_QQ_SPLASH_AD to true), "wechat")
        assertEquals(mapOf("module_enabled" to true, "ui_theme" to "dark"), ConfigDocument.decode(bytes, "wechat"))
    }

    @Test fun `普通配置备份排除AI Provider路由和密钥`() {
        val secret = "mimo-private-key"
        val bytes = ConfigDocument.encode(mapOf(
                "api_profiles" to "{\"secret\":\"$secret\"}",
                "api_active_profile" to "mimo",
                "capability_routes" to "{\"CHAT\":\"mimo\"}"), "wechat")

        assertEquals(emptyMap<String, Any>(), ConfigDocument.decode(bytes, "wechat"))
        assertFalse(bytes.toString(Charsets.UTF_8).contains(secret))
    }

    @Test fun `宿主版本及格式错误整体拒绝`() {
        rejected(input("{}", "qq"))
        rejected(input("{}", version = 3))
        rejected("[]".toByteArray())
        rejected(input("{\"module_enabled\":\"true\"}"))
        rejected(input("{\"module_enabled\":true,\"ui_theme\":1}"))
        rejected(input("{\"diag_status\":\"ready\"}"))
    }

    @Test fun `旧合法文件过滤内部缓存并核对可识别宿主`() {
        val bytes = input("{\"module_enabled\":false,\"tablet_pad_entries\":\"old\"}", "8.0.80(3220)", 1)
        assertEquals(mapOf("module_enabled" to false), ConfigDocument.decode(bytes, "wechat"))
        rejected(bytes, "qq")
        rejected(input("{}", "未检测到", 1))
    }

    @Test fun `超大文件及长值拒绝`() {
        rejected(ByteArray(ConfigDocument.MAX_BYTES + 1))
        rejected(input("{\"ui_theme\":\"${"a".repeat(16385)}\"}"))
    }
}
