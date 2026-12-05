package com.x.feature.wechat

import com.x.data.EditBackup
import com.x.data.EditBackupStore
import com.x.data.QuotedEditBackup
import com.x.data.EditMessageIdentity

/** 消息原文恢复结果。 */
enum class EditRestoreResult {
    COMPLETE, MISSING, READ_FAILED, MAIN_FAILED, QUOTE_FAILED, CLEANUP_FAILED
}

/** 编辑前备份与主消息、引用消息恢复。 */
internal class EditMessageRecovery(private val store: EditBackupStore) {
    companion object {
        fun canRefresh(backup: EditBackup?, identity: EditMessageIdentity,
                       cached: String, stored: String): Boolean {
            if (backup?.identity != identity) return false
            val known = setOf(backup.content, backup.previousContent, backup.expectedContent)
            return cached in known && stored in known
        }
    }
    fun read(msgId: String): EditBackup? = store.read(msgId)

    fun backup(backup: EditBackup): EditBackup? = runCatching { store.save(backup) }.getOrNull()

    fun restore(
            msgId: String,
            main: (EditBackup) -> Boolean,
            quote: (EditBackup, QuotedEditBackup) -> Boolean
    ): EditRestoreResult {
        val backup = try {
            store.read(msgId) ?: return EditRestoreResult.MISSING
        } catch (_: Exception) {
            return EditRestoreResult.READ_FAILED
        }
        if (!runCatching { main(backup) }.getOrDefault(false)) return EditRestoreResult.MAIN_FAILED
        if (backup.quoted != null && !runCatching { quote(backup, backup.quoted) }.getOrDefault(false)) {
            return EditRestoreResult.QUOTE_FAILED
        }
        return if (runCatching { store.delete(msgId, backup) }.getOrDefault(false)) EditRestoreResult.COMPLETE
            else EditRestoreResult.CLEANUP_FAILED
    }
}
