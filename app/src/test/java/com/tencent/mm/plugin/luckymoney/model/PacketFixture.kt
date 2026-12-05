package com.tencent.mm.plugin.luckymoney.model

/** 红包锚点形状夹具。 */
class PacketFixture {

    /** 红包时间格式化方法。 */
    fun format(context: android.content.Context, millis: Long): String = ""

    /** 红包网络回调方法。 */
    fun onGYNetEnd(errType: Int, errMsg: String, body: org.json.JSONObject) {}

    /** 参数类型不符的网络回调。 */
    fun wrongNetEnd(errType: Int, errMsg: String, body: Any) {}

    /** 参数类型不符的时间格式化。 */
    fun wrongFormat(context: android.content.Context, millis: Int): String = ""
}
