package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class GroupMemberInviterTest {
    private fun field(tag: Int, bytes: ByteArray): ByteArray {
        val size = bytes.size
        val length = if (size < 128) byteArrayOf(size.toByte())
                else byteArrayOf((size or 128).toByte(), (size ushr 7).toByte())
        return byteArrayOf(tag.toByte()) + length + bytes
    }

    private fun member(id: String, inviter: String = "", nickname: String = ""): ByteArray =
            field(10, field(34, inviter.toByteArray()) + byteArrayOf(24, 1) +
                    field(10, id.toByteArray()) + field(18, nickname.toByteArray()))

    @Test fun `按成员匹配邀请人且备注优先于群昵称`() {
        val target = member("target", "inviter", "甲".repeat(50))
        val inviter = member("inviter", "unrelated", " 群昵称 ")
        val other = member("other", "someone")
        for (room in listOf(target + other + inviter, inviter + other + target)) {
            val remark = GroupMemberInviter.resolve(room, "target") {
                assertEquals("inviter", it)
                " 我的备注 "
            }
            assertEquals("inviter", remark.username)
            assertEquals("我的备注", remark.label)
            val nickname = GroupMemberInviter.resolve(room, "target") { it }
            assertEquals("inviter", nickname.username)
            assertEquals("群昵称", nickname.label)
        }
        val fallback = GroupMemberInviter.resolve(target, "target") { "" }
        assertEquals("inviter", fallback.username)
        assertEquals("inviter", fallback.label)
    }

    @Test fun `缺少记录和自行进群不取其他成员的邀请人`() {
        val room = member("other", "someone") + member("empty") + member("self", "self")
        for (id in listOf("missing", "empty", "room@chatroom")) {
            val inviter = GroupMemberInviter.resolve(room, id) { error("不应查询联系人") }
            assertEquals("", inviter.username)
            assertEquals("无记录", inviter.label)
        }
        val self = GroupMemberInviter.resolve(room, "self") { error("不应查询联系人") }
        assertEquals("", self.username)
        assertEquals("自行进群", self.label)
    }

    @Test fun `损坏的成员长度不能越界取到下一条记录`() {
        val broken = field(10, byteArrayOf(10, 1, 97, 34, 42)) + member("b", "other")
        assertThrows(IllegalArgumentException::class.java) {
            GroupMemberInviter.resolve(broken, "a") { error("不应读取相邻记录") }
        }
    }

    @Test fun snapshotRequiresCompleteMembershipAndCurrentAccount() {
        val data = member("self") + member("a", nickname = "甲")
        val expected = mapOf("self" to "", "a" to "甲")
        assertEquals(expected, GroupActivity.snapshot("self", "a;self;", data))
        assertNull(GroupActivity.snapshot("other", "a;self", data))
        assertNull(GroupActivity.snapshot("self", "a;self;b", data))
        assertNull(GroupActivity.snapshot("self", "a;self", data + member("a")))
    }

    @Test fun groupNoticesOnlyCompareStableMembersAndConfirmedDepartures() {
        val before = mapOf("self" to "", "a" to "甲", "b" to "乙")
        val after = mapOf("self" to "我", "a" to "新名", "c" to "丙")
        assertTrue(GroupActivity.changes(null, before, "self").isEmpty())
        assertTrue(GroupActivity.changes(before, before, "self").isEmpty())
        assertTrue(GroupActivity.changes(before, after - "self", "self").isEmpty())
        val result = GroupActivity.changes(before, after, "self").map { it.event }
        assertEquals(listOf(GroupNotice.RENAME, GroupNotice.LEAVE), result)
        assertTrue(GroupActivity.changes(before + mapOf("c" to "", "d" to ""),
                mapOf("self" to ""), "self").isEmpty())
        assertEquals(GroupNotice.RENAME, GroupActivity.Change("a", "甲", "").event)
    }
}
