package com.x.data

import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 编辑消息所属账号、数据库、表和记录身份。 */
@Serializable
internal data class EditMessageIdentity(
        val account: String,
        val databasePath: String,
        val table: String,
        val msgId: Long,
        val talker: String,
        val msgSvrId: Long,
        val createTime: Long,
        val type: Int,
        val isSend: Int
) {
    val valid: Boolean get() = account.isNotBlank() && databasePath.isNotBlank() &&
            table.matches(Regex("message[A-Za-z0-9_]*")) && msgId > 0L && talker.isNotBlank() &&
            createTime > 0L && type > 0 && isSend in 0..1

    val key: String get() {
        val value = listOf(account, databasePath, table, msgId.toString())
                .joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }

    val selection: String get() =
            "msgId=? AND talker=? AND msgSvrId=? AND createTime=? AND type=? AND isSend=?"

    val arguments: Array<String> get() = arrayOf(msgId.toString(), talker, msgSvrId.toString(),
            createTime.toString(), type.toString(), isSend.toString())

    fun encode(): String = Json.encodeToString(this)

    companion object {
        fun decode(value: String): EditMessageIdentity = Json.decodeFromString<EditMessageIdentity>(value)
                .also { require(it.valid) { "备份消息身份无效" } }
    }
}
