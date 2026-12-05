package com.x.feature.wechat

import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.feature.wechat.VoiceSendChain.Origin
import org.junit.Assert.*
import org.junit.Test

class VoiceSendSwitchTest {
    private class Config : ConfigSource {
        val flags = mutableMapOf<String, Boolean>()
        override val origin = "test"
        override fun getBoolean(key: String, default: Boolean) = flags[key] ?: default
        override fun getString(key: String, default: String) = default
    }

    @Test fun `总开关关闭时三个入口均关闭`() {
        val config = Config().apply { flags.putAll(mapOf(XConfig.KEY_ENABLED to false,
                XConfig.KEY_VOICE_FORWARD to true, XConfig.KEY_REPEAT_MESSAGE to true)) }
        for (origin in Origin.entries) assertFalse(VoiceSendChain.enabled(config, origin))
    }

    @Test fun `聊天与收藏分别受子开关约束`() {
        val config = Config().apply { flags[XConfig.KEY_VOICE_FORWARD] = true }
        assertTrue(VoiceSendChain.enabled(config, Origin.CHAT))
        config.flags[XSettings.KEY_CHAT_VOICE_FORWARD] = false
        assertFalse(VoiceSendChain.enabled(config, Origin.CHAT))
        assertTrue(VoiceSendChain.enabled(config, Origin.FAVORITE))
        config.flags[XSettings.KEY_FAVORITE_VOICE_FORWARD] = false
        assertFalse(VoiceSendChain.enabled(config, Origin.FAVORITE))
    }

    @Test fun `复读不依赖语音转发开关`() {
        val config = Config().apply { flags[XConfig.KEY_REPEAT_MESSAGE] = true }
        assertTrue(VoiceSendChain.enabled(config, Origin.REPEAT))
        assertFalse(VoiceSendChain.enabled(config, Origin.CHAT))
        config.flags[XConfig.KEY_REPEAT_MESSAGE] = false
        assertFalse(VoiceSendChain.enabled(config, Origin.REPEAT))
    }

    @Test fun `缺少配置不复用旧请求的开关`() {
        for (origin in Origin.entries) assertFalse(VoiceSendChain.enabled(null, origin))
    }
}
