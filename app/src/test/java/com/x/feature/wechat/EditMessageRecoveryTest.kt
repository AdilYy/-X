package com.x.feature.wechat

import com.x.data.EditBackup
import com.x.data.EditBackupStore
import com.x.data.QuotedEditBackup
import org.junit.Assert.*
import org.junit.Test

class EditMessageRecoveryTest {
    private class Store : EditBackupStore {
        var saved: EditBackup? = EditBackup("1", "original", QuotedEditBackup(2, "quote"))
        var failRead = false
        var failSave = false
        var failDelete = false
        var deleted = 0
        override fun read(msgId: String): EditBackup? {
            check(!failRead)
            return saved
        }
        override fun save(backup: EditBackup): EditBackup? {
            check(!failSave)
            return (saved ?: backup).also { saved = it }
        }
        override fun delete(msgId: String, expected: EditBackup?): Boolean {
            if (failDelete) return false
            if (expected != null && saved != expected) return false
            deleted++
            saved = null
            return true
        }
    }

    @Test fun `备份失败不给出可写入原文且不删除已有备份`() {
        val store = Store().apply { failSave = true }
        assertNull(EditMessageRecovery(store).backup(EditBackup("1", "edited")))
        assertEquals("original", store.saved?.content)
        assertEquals(0, store.deleted)
    }

    @Test fun `重复备份保留首次原文和引用原文`() {
        val store = Store()
        val backup = EditMessageRecovery(store).backup(EditBackup("1", "edited", QuotedEditBackup(2, "edited quote")))
        assertEquals("original", backup?.content)
        assertEquals("quote", backup?.quoted?.content)
    }

    @Test fun `主消息失败不恢复引用也不删除备份`() {
        val store = Store()
        var quoted = false
        val result = EditMessageRecovery(store).restore("1", { false }, { _, _ -> quoted = true; true })
        assertEquals(EditRestoreResult.MAIN_FAILED, result)
        assertFalse(quoted)
        assertNotNull(store.saved)
        assertEquals(0, store.deleted)
    }

    @Test fun `引用恢复失败保留完整备份且下次可完成`() {
        val store = Store()
        val recovery = EditMessageRecovery(store)
        val written = mutableListOf<String>()
        assertEquals(EditRestoreResult.QUOTE_FAILED, recovery.restore("1", {
            written.add(it.content); true
        }, { _, _ -> false }))
        assertNotNull(store.saved)
        assertEquals(0, store.deleted)
        assertEquals(EditRestoreResult.COMPLETE, recovery.restore("1", {
            written.add(it.content); true
        }, { _, quote -> written.add(quote.content); true }))
        assertEquals(listOf("original", "original", "quote"), written)
        assertNull(store.saved)
        assertEquals(1, store.deleted)
    }

    @Test fun `引用异常保留备份`() {
        val store = Store()
        assertEquals(EditRestoreResult.QUOTE_FAILED,
                EditMessageRecovery(store).restore("1", { true }, { _, _ -> error("offline") }))
        assertNotNull(store.saved)
    }

    @Test fun `读取失败不执行宿主操作`() {
        val store = Store().apply { failRead = true }
        assertEquals(EditRestoreResult.READ_FAILED,
                EditMessageRecovery(store).restore("1", { error("must not run") }, { _, _ -> error("must not run") }))
        assertEquals(0, store.deleted)
    }

    @Test fun `备份不存在不执行宿主操作`() {
        val store = Store().apply { saved = null }
        assertEquals(EditRestoreResult.MISSING,
                EditMessageRecovery(store).restore("1", { error("must not run") }, { _, _ -> error("must not run") }))
    }

    @Test fun `清理失败单列状态并可重试`() {
        val store = Store().apply { failDelete = true }
        val recovery = EditMessageRecovery(store)
        assertEquals(EditRestoreResult.CLEANUP_FAILED, recovery.restore("1", { true }, { _, _ -> true }))
        assertNotNull(store.saved)
        store.failDelete = false
        assertEquals(EditRestoreResult.COMPLETE, recovery.restore("1", { true }, { _, _ -> true }))
    }

    @Test fun `无引用备份只恢复主消息`() {
        val store = Store().apply { saved = EditBackup("1", "text") }
        assertEquals(EditRestoreResult.COMPLETE,
                EditMessageRecovery(store).restore("1", { it.content == "text" }, { _, _ -> error("must not run") }))
        assertNull(store.saved)
    }

    @Test fun `恢复期间新增编辑不能删除新备份`() {
        val store = Store().apply { saved = EditBackup("1", "text") }
        val result = EditMessageRecovery(store).restore("1", {
            store.saved = it.copy(expectedContent = "new edit")
            true
        }, { _, _ -> true })
        assertEquals(EditRestoreResult.CLEANUP_FAILED, result)
        assertEquals("new edit", store.saved?.expectedContent)
        assertEquals(0, store.deleted)
    }
}
