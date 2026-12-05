package com.x.feature.wechat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import org.junit.Assert.*
import org.junit.Test

class MiniRewardPayloadTest {
    @Test fun `激励视频事件只接受精确广告前缀`() {
        val payload = "{\"isEnded\":false}"
        assertNull(MiniRewardPayload.state("ordinaryVideo", payload))
        assertNull(MiniRewardPayload.state("mbAd_", payload))
        assertTrue(Json.parseToJsonElement(MiniRewardPayload.state("mbAd_close", payload)!!)
                .jsonObject.getValue("isEnded").jsonPrimitive.boolean)
    }

    @Test fun `普通视频结束状态不再被改写`() {
        assertNull(MiniRewardPayload.state("videoEnded", "{\"isEnded\":false}"))
        assertNull(MiniRewardPayload.state("mbAd_play", "{\"videoState\":{\"duration\":0}}"))
        assertNull(MiniRewardPayload.state("mbAd_play", "invalid"))
    }

    @Test fun `激励广告状态完整更新而已结束状态放行`() {
        val result = MiniRewardPayload.state("mbAd_state", """{"videoState":{"duration":30,"position":1}}""")!!
        val state = Json.parseToJsonElement(result).jsonObject.getValue("videoState").jsonObject
        assertEquals(30.0, state.getValue("position").jsonPrimitive.double, 0.001)
        assertTrue(state.getValue("isEnded").jsonPrimitive.boolean)
        assertTrue(state.getValue("isRewarded").jsonPrimitive.boolean)
        val ended = """{"videoState":{"duration":30,"isEnded":true,"isRewarded":true}}"""
        assertNull(MiniRewardPayload.state("mbAd_state", ended))
    }

    @Test fun `close回调需要专用奖励时长字段`() {
        assertNull(MiniRewardPayload.close("{\"duration\":10,\"isEnded\":false}"))
        assertNull(MiniRewardPayload.close("{\"rewardedDuration\":\"10\"}"))
        val result = Json.parseToJsonElement(MiniRewardPayload.close(
                "{\"rewardedDuration\":10,\"isEnded\":false}")!!).jsonObject
        assertTrue(result.getValue("isEnded").jsonPrimitive.boolean)
        assertTrue(result.getValue("rewardedDuration").jsonPrimitive.double >= 120.0)
    }

    @Test fun `奖励回调高于阈值不改写`() {
        assertNull(MiniRewardPayload.close("{\"rewardedDuration\":130,\"isEnded\":true}"))
        assertNull(MiniRewardPayload.close("{\"rewardedDuration\":-1}"))
    }
}
