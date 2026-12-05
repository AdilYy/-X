package com.x.data

import org.junit.Assert.*
import org.junit.Test

class EditBackupIdentityTest {
    private fun identity() = EditMessageIdentity("one", "/one/message.db", "message", 1,
            "peer", 100, 1700000000000, 1, 0)

    @Test fun `相同本地编号按账号数据库和分表隔离`() {
        val id = identity()
        assertEquals(4, setOf(id.key, id.copy(account = "two").key,
                id.copy(databasePath = "/two/message.db").key, id.copy(table = "message_2").key).size)
    }

    @Test fun `身份存储往返保持全部字段`() {
        val id = identity().copy(talker = "群聊\"\\\n")
        assertEquals(id, EditMessageIdentity.decode(id.encode()))
    }

    @Test fun `无效身份和非消息表不可使用`() {
        assertFalse(identity().copy(account = "").valid)
        assertFalse(identity().copy(databasePath = "").valid)
        assertFalse(identity().copy(table = "message; DELETE").valid)
        assertFalse(identity().copy(table = "rconversation").valid)
        assertFalse(identity().copy(msgId = 0).valid)
        assertThrows(IllegalArgumentException::class.java) {
            EditMessageIdentity.decode(identity().copy(talker = "").encode())
        }
    }

    @Test fun `同编号换会话或服务端号不可覆盖旧备份`() {
        val old = EditBackup("1", "original", identity = identity(), expectedContent = "edited")
        for (next in listOf(identity().copy(talker = "another"), identity().copy(msgSvrId = 200),
                identity().copy(createTime = 1700000000001))) {
            assertThrows(IllegalArgumentException::class.java) {
                old.update(EditBackup("1", "edited", identity = next, expectedContent = "next"))
            }
        }
    }

    @Test fun `正文在备份之外变化时不更新恢复边界`() {
        val old = EditBackup("1", "original", identity = identity(), expectedContent = "edited")
        assertThrows(IllegalArgumentException::class.java) {
            old.update(EditBackup("1", "external", identity = identity(), expectedContent = "next"))
        }
    }

    @Test fun `重复编辑保留原文且记录最近两种可能正文`() {
        val old = EditBackup("1", "original", identity = identity(), expectedContent = "edited")
        val next = old.update(EditBackup("1", "edited", identity = identity(), expectedContent = "next"))
        assertEquals("original", next.content)
        assertEquals("edited", next.previousContent)
        assertEquals("next", next.expectedContent)
        assertTrue(next.accepts("original"))
        assertTrue(next.accepts("edited"))
        assertTrue(next.accepts("next"))
        assertFalse(next.accepts("unrelated"))
    }

    @Test fun `引用再次编辑保留引用最早原文`() {
        val quote = identity().copy(msgId = 2, msgSvrId = 200)
        val old = EditBackup("1", "original", QuotedEditBackup(2, "quote original", quote, "quote edited"),
                identity(), "edited")
        val next = old.update(EditBackup("1", "edited",
                QuotedEditBackup(2, "quote edited", quote, "quote next"), identity(), "next"))
        assertEquals("quote original", next.quoted?.content)
        assertEquals("quote edited", next.quoted?.previousContent)
    }

    @Test fun `无身份的旧备份不能被认领为新备份`() {
        val legacy = EditBackup("1", "legacy")
        assertThrows(IllegalArgumentException::class.java) {
            legacy.update(EditBackup("1", "current", identity = identity()))
        }
    }
}
