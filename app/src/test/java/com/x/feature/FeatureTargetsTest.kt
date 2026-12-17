package com.x.feature

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 按进程裁剪解析目标时只取本进程功能声明的目标，声明本身必须落在内置规则里。 */
class FeatureTargetsTest {

    private fun ruleIds(): Set<String> {
        val file = listOf(
                File("app/src/main/assets/anchors/wechat.json"),
                File("src/main/assets/anchors/wechat.json")
        ).firstOrNull { it.isFile }
        assertTrue("缺少微信规则", file != null)
        val root = com.google.gson.JsonParser.parseString(file!!.readText()).asJsonObject
        return root.getAsJsonArray("rules").map { it.asJsonObject.get("id").asString }.toSet()
    }

    @Test
    fun `小程序进程只解析小程序广告用到的目标`() {
        assertEquals(
                setOf("appbrand_splash_ad_gate", "appbrand_splash_ad_request",
                        "mini_ad_request", "brand_ad_transfer", "channels_reward_receiver",
                        "playable_status_new", "playable_status_old", "appbrand_js_runtime",
                        "appbrand_launch_request", "appbrand_private_open_url"),
                FeatureRegistry.scopedTargets(FeatureRegistry.WECHAT, setOf(FeatureProcess.WEB))
        )
    }

    @Test
    fun `没有适用功能的进程不解析目标`() {
        assertTrue(FeatureRegistry.scopedTargets(FeatureRegistry.WECHAT, setOf(FeatureProcess.AUX)).isEmpty())
    }

    @Test
    fun `总开关关闭时只解析常驻入口的目标`() {
        assertTrue(FeatureRegistry.scopedTargets(
                FeatureRegistry.WECHAT, setOf(FeatureProcess.MAIN), onlyLocked = true).isEmpty())
    }

    @Test
    fun `功能声明的目标都在内置规则里`() {
        val known = ruleIds()
        val missing = FeatureRegistry.of(FeatureRegistry.WECHAT)
                .flatMap { it.requiredTargets + it.optionalTargets }
                .filterNot { it in known }
                .distinct()
        assertEquals(emptyList<String>(), missing)
    }
}
