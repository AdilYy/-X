package com.x.feature.wechat

import org.json.JSONObject

/** 领取、拆包与转账确认的业务响应。 */
internal object PaymentResponses {
    fun matches(json: JSONObject, id: String): Boolean {
        val response = json.optString("sendId").ifBlank { json.optString("sendid") }
        return response.isBlank() || response == id
    }

    fun timing(code: Int, json: JSONObject?, id: String): String? = json?.takeIf {
        code == 0 && matches(it, id) && (!it.has("retcode") || it.optInt("retcode", -1) == 0)
    }?.optString("timingIdentifier")?.takeIf(String::isNotBlank)

    fun redPacketFen(code: Int, json: JSONObject?, id: String): Long? = json?.takeIf {
        code == 0 && matches(it, id) && it.optInt("retcode", -1) == 0 && it.optInt("receiveStatus", -1) == 2
    }?.optLong("amount", 0)?.takeIf { it > 0 }

    fun transferConfirmed(code: Int, json: JSONObject?): Boolean = code == 0 && json != null &&
            (!json.has("retcode") || json.optInt("retcode", -1) == 0) &&
            json.optJSONObject("intercept_win") == null && json.optString("half_page_info").isBlank() &&
            (json.optJSONObject("real_name_info")?.optString("guide_flag", "0") ?: "0") == "0"
}
