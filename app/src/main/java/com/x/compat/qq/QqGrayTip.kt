package com.x.compat.qq

/**
 * 本地灰条的 JSON 内容。
 *
 * 宿主内核按 `addLocalJsonGrayTipMsg` 收下这段结构后自行渲染：外层固定 `align` 与
 * `items`，每项按 `type` 区分纯文本与可点击的用户。`busiId` 决定按单聊还是群聊灰条渲染，
 * 与内容一起构成一次完整的插入请求。
 */
object QqGrayTip {

    /** 单聊灰条的业务号。 */
    const val BUSI_C2C = 2021L

    /** 群聊灰条的业务号。 */
    const val BUSI_GROUP = 2022L

    /** 会话类型对应的业务号。 */
    fun busiId(chatType: Int): Long = if (chatType == 2) BUSI_GROUP else BUSI_C2C

    /** 灰条是否支持把这段 uid 渲染成可点击的用户：会话 uid 固定 24 位且带 `u_` 前缀。 */
    fun clickable(uid: String): Boolean = uid.length == UID_LENGTH && uid.startsWith(UID_PREFIX)

    /** 灰条内容构造器。 */
    class Builder {

        private val items = ArrayList<String>(4)

        /** 追加一段纯文本。 */
        fun text(value: String): Builder {
            if (value.isNotEmpty()) {
                items.add("{\"txt\":" + quote(value) + ",\"type\":\"nor\"}")
            }
            return this
        }

        /** 追加一个可点击的用户。 */
        fun user(uid: String, name: String): Builder {
            if (name.isEmpty()) return text(uid)
            val uidField = if (clickable(uid)) {
                ",\"jp\":" + quote(uid) + ",\"tp\":\"0\",\"type\":\"qq\",\"uid\":" + quote(uid)
            } else {
                ""
            }
            items.add("{\"col\":\"3\",\"nm\":" + quote(name) + uidField + "}")
            return this
        }

        /** 空内容返回空串，调用方据此跳过插入。 */
        fun build(): String =
                if (items.isEmpty()) "" else
                    "{\"align\":\"center\",\"items\":[" + items.joinToString(",") + "]}"
    }

    /** 转义一个 JSON 字符串字面量，控制字符按 `\uXXXX` 写出。 */
    private fun quote(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (ch in value) {
            when {
                ch == '"' -> out.append("\\\"")
                ch == '\\' -> out.append("\\\\")
                ch == '\n' -> out.append("\\n")
                ch == '\r' -> out.append("\\r")
                ch == '\t' -> out.append("\\t")
                ch < ' ' -> out.append(String.format("\\u%04x", ch.code))
                else -> out.append(ch)
            }
        }
        out.append('"')
        return out.toString()
    }

    private const val UID_PREFIX = "u_"
    private const val UID_LENGTH = 24
}
