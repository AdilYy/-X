package com.x.feature.wechat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** 有激励广告事件或专用奖励字段的 JSON 状态。 */
internal object MiniRewardPayload {
    fun state(event: String, payload: String): String? {
        if (!event.startsWith("mbAd_") || event.length == 5) return null
        val root = parse(payload) ?: return null
        val state = root["videoState"] as? JsonObject
        if (state == null) {
            if ((root["isEnded"] as? JsonPrimitive)?.booleanOrNull != false) return null
            return JsonObject(root + ("isEnded" to JsonPrimitive(true))).toString()
        }
        val total = number(state["duration"] as? JsonPrimitive) ?: return null
        if (total <= 0.0) return null
        if ((state["isEnded"] as? JsonPrimitive)?.booleanOrNull == true &&
                (state["isRewarded"] as? JsonPrimitive)?.booleanOrNull == true) return null
        val patched = JsonObject(state + mapOf(
                "position" to JsonPrimitive(total), "isEnded" to JsonPrimitive(true),
                "isRewarded" to JsonPrimitive(true), "isPauseByUser" to JsonPrimitive(false),
                "countDown" to JsonPrimitive(0), "endTime" to JsonPrimitive(System.currentTimeMillis())))
        return JsonObject(root + ("videoState" to patched)).toString()
    }

    fun close(payload: String): String? {
        val root = parse(payload) ?: return null
        val duration = number(root["rewardedDuration"] as? JsonPrimitive) ?: return null
        if (duration < 0.0) return null
        val values = root.toMutableMap()
        var changed = false
        if (duration < 120.0) {
            values["rewardedDuration"] = JsonPrimitive(120.5)
            changed = true
        }
        if ((root["isEnded"] as? JsonPrimitive)?.booleanOrNull == false) {
            values["isEnded"] = JsonPrimitive(true)
            changed = true
        }
        return if (changed) JsonObject(values).toString() else null
    }

    private fun parse(payload: String): JsonObject? = runCatching {
        Json.parseToJsonElement(payload) as? JsonObject
    }.getOrNull()

    private fun number(value: JsonPrimitive?): Double? {
        if (value == null || value.isString) return null
        return value.doubleOrNull?.takeIf { it.isFinite() }
    }
}
