package com.x.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ConfigDocumentTest {
    private fun input(settings: String, host: String = "wechat", version: Int = 3) =
            """{"version":$version,"host":"$host","settings":$settings}""".toByteArray()
    private fun rejected(bytes: ByteArray, host: String = "wechat") =
            assertTrue(runCatching { ConfigDocument.decode(bytes, host) }.isFailure)

    @Test fun `导出只包含当前宿主的用户配置`() {
        val bytes = ConfigDocument.encode(mapOf("module_enabled" to true, "ui_theme" to "dark",
                "tablet_pad_entries" to "cache", "diag_status" to "ready", XConfig.KEY_QQ_SPLASH_AD to true), "wechat")
        assertEquals(mapOf("module_enabled" to true, "ui_theme" to "dark"), ConfigDocument.decode(bytes, "wechat"))
    }

    @Test fun `接口配置由独立段落导出且不进入模块设置`() {
        val secret = "mimo-private-key"
        val ai = Json.parseToJsonElement("""{"providers":[{"id":"mimo","key":"$secret"}]}""").jsonObject
        val api = Json.parseToJsonElement("""{"profiles":[{"id":"general"}]}""").jsonObject
        val bytes = ConfigDocument.encode(mapOf(
                "api_profiles" to "{\"secret\":\"$secret\"}",
                "api_active_profile" to "mimo",
                "capability_routes" to "{\"CHAT\":\"mimo\"}"), "wechat", ai, api)

        val document = ConfigDocument.read(bytes, "wechat")
        assertEquals(emptyMap<String, Any>(), document.settings)
        assertEquals(ai, document.ai)
        assertEquals(api, document.api)
        assertTrue(bytes.toString(Charsets.UTF_8).contains(secret))
    }

    @Test fun `QQ 导出只保留 QQ 配置且可省略接口段`() {
        val bytes = ConfigDocument.encode(mapOf(
                XConfig.KEY_ANTI_REVOKE to true,
                "ui_theme" to "dark",
                XSettings.KEY_GAME_EMOJI_MODE to "dice",
                XConfig.KEY_QQ_SPLASH_AD to true), "qq")
        val document = ConfigDocument.read(bytes, "qq")
        assertEquals(mapOf(XConfig.KEY_ANTI_REVOKE to true, "ui_theme" to "dark",
                XConfig.KEY_QQ_SPLASH_AD to true), document.settings)
        assertNull(document.ai)
        assertNull(document.api)
    }

    @Test fun `宿主版本及格式错误整体拒绝`() {
        rejected(input("{}", "qq"))
        rejected(input("{}", version = 1))
        rejected(input("{}", version = 2))
        rejected(input("{}", version = 4))
        rejected("[]".toByteArray())
        rejected(input("{\"module_enabled\":\"true\"}"))
        rejected(input("{\"module_enabled\":true,\"ui_theme\":1}"))
        rejected(input("{\"diag_status\":\"ready\"}"))
    }

    @Test fun `超大文件及长值拒绝`() {
        rejected(ByteArray(ConfigDocument.MAX_BYTES + 1))
        rejected(input("{\"ui_theme\":\"${"a".repeat(16385)}\"}"))
    }
}
