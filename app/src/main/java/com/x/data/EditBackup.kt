package com.x.data

/** 消息原文与关联引用原文。 */
internal data class EditBackup(
        val msgId: String,
        val content: String,
        val quoted: QuotedEditBackup? = null,
        val identity: EditMessageIdentity? = null,
        val expectedContent: String = content,
        val previousContent: String = content
) {
    val key: String get() = identity?.key ?: msgId
    fun accepts(content: String): Boolean = content == this.content ||
            content == expectedContent || content == previousContent

    fun update(next: EditBackup): EditBackup {
        require(identity != null && identity == next.identity) { "备份消息身份不一致" }
        require(accepts(next.previousContent)) { "消息正文已在备份之外变化" }
        val quote = when {
            next.quoted == null -> quoted
            quoted == null -> next.quoted
            else -> {
                require(quoted.identity != null && quoted.identity == next.quoted.identity) {
                    "引用消息身份不一致"
                }
                require(quoted.accepts(next.quoted.previousContent)) { "引用原文已在备份之外变化" }
                next.quoted.copy(content = quoted.content)
            }
        }
        return next.copy(content = content, quoted = quote)
    }
}

/** 被引用消息的原文。 */
internal data class QuotedEditBackup(
        val msgId: Long,
        val content: String,
        val identity: EditMessageIdentity? = null,
        val expectedContent: String = content,
        val previousContent: String = content
) {
    fun accepts(content: String): Boolean = content == this.content ||
            content == expectedContent || content == previousContent
}

/** 消息编辑备份存储。 */
internal interface EditBackupStore {
    fun read(msgId: String): EditBackup?
    fun save(backup: EditBackup): EditBackup?
    fun delete(msgId: String, expected: EditBackup? = null): Boolean
}
