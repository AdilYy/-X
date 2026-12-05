package com.x.feature.wechat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.util.Locale

/** 广告请求参数与响应控制字段的定点清理。 */
internal object AdPayloadCleaner {
    data class Edit(val text: String, val matched: Int, val changed: Int)

    private val arrays = setOf("ad_slot_data", "advertisement_info", "no_ad_indicator_info")
    private val slots = setOf("ad_unit_id", "adunitid", "adUnitId", "pos_id", "ad_slot", "ad_slot_data")
    private val keys = arrays + setOf("advertisement_num", "check_ad_resp")
    const val MAX_JSON_CHARS = 1_048_576

    fun request(text: String): Edit? {
        val root = parse(text) ?: return null
        val api = (root["api_name"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?.lowercase(Locale.ROOT) ?: return null
        if (listOf("advert", "adunit", "ad_unit").none { it in api }) return null
        val data = root["data"] as? JsonObject ?: return null
        val present = slots.filter { it in data }
        if (present.isEmpty()) return null
        val changed = JsonObject(root + ("data" to JsonObject(data.filterKeys { it !in slots })))
        return Edit(changed.toString(), present.size, present.size)
    }

    fun response(text: String, slotOnly: Boolean = false): Edit? {
        if (keys.none { it in text }) return null
        val root = parse(text) ?: return null
        if (slotOnly && "ad_slot_data" !in root) return null
        var matched = 0
        var changed = 0
        val result = root.toMutableMap()
        for (key in keys) {
            val value = root[key] ?: continue
            val replacement: JsonElement = when {
                key in arrays && value is JsonArray -> JsonArray(emptyList())
                key == "advertisement_num" && value is JsonPrimitive &&
                        !value.isString && value.intOrNull != null -> JsonPrimitive(0)
                key == "check_ad_resp" && value is JsonObject -> {
                    val fields = value.toMutableMap()
                    (value["aid"] as? JsonPrimitive)?.let { aid ->
                        fields["aid"] = if (aid.isString) JsonPrimitive("0") else JsonPrimitive(0)
                    }
                    for (name in listOf("del_aid", "offline_aid", "online_aid")) {
                        if (value[name] is JsonArray) fields[name] = JsonArray(emptyList())
                    }
                    JsonObject(fields)
                }
                else -> continue
            }
            matched++
            if (replacement != value) {
                result[key] = replacement
                changed++
            }
        }
        if (matched == 0) return null
        return Edit(if (changed == 0) text else JsonObject(result).toString(), matched, changed)
    }

    fun isCreativeName(bytes: ByteArray): Boolean {
        if (bytes.size !in 9..256) return false
        val name = bytes.toString(Charsets.US_ASCII)
        return name.startsWith("ad_card") && name.drop(7).firstOrNull()?.isDigit() == true &&
                name.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }

    private fun parse(text: String): JsonObject? {
        if (text.length > MAX_JSON_CHARS || !text.trimStart().startsWith('{')) return null
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in text) {
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{', '[' -> if (++depth > 64) return null
                '}', ']' -> if (--depth < 0) return null
            }
        }
        if (depth != 0 || quoted) return null
        return try { Json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null }
    }
}
