package com.x.feature.wechat

import com.x.config.ConfigDocument
import com.x.config.XSettings
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class GroupActivityTest {
    private val local = "100@chatroom"
    private val shared = "200@chatroom"
    private val other = "300@chatroom"
    private val both = GroupActivityPolicy(local = setOf(local, shared), send = setOf(shared), autoSend = true)
    private val changes = listOf(GroupActivity.Change("alice", "", null), GroupActivity.Change("bob", "乙", "新名"))
    private val inserted = mutableListOf<String>()
    private val sent = mutableListOf<String>()

    private fun notify(policy: GroupActivityPolicy, room: String, active: () -> Boolean = { true }) {
        policy.deliver(room, changes, 42, active, { "公开昵称" }, inserted::add, sent::add)
    }

    @Test fun burstsAreCoalescedAndOpenRoomsHaveReservedSlots() {
        assertEquals(1200L, GroupActivity.checkDelay(false, false, 0, null, 0))
        repeat(10_000) { assertNull(GroupActivity.checkDelay(false, true, 1, 0, it.toLong())) }
        assertEquals(59000L, GroupActivity.checkDelay(false, false, 1, 1000, 2000))
        assertEquals(4000L, GroupActivity.checkDelay(true, true, 1, 1000, 2000))
        assertNull(GroupActivity.checkDelay(false, false, 12, null, 0))
        assertEquals(1200L, GroupActivity.checkDelay(true, false, 12, null, 0))
        assertNull(GroupActivity.checkDelay(true, false, 16, null, 0))
    }

    @Test fun emptyAndUnselectedRoomsStaySilent() {
        notify(GroupActivityPolicy(), local)
        notify(both, other)
        notify(GroupActivityPolicy(send = setOf(shared)), shared)
        notify(both.copy(leave = false, rename = false), shared)
        assertTrue(inserted.isEmpty() && sent.isEmpty())
    }

    @Test fun selectedRoomsUseOnlyOneRoute() {
        notify(both, local)
        notify(both, shared)
        assertEquals(listOf("公开昵称 退群了", "乙 将群昵称改为 新名"), inserted)
        assertEquals(listOf("公开昵称 退群了\n乙 将群昵称改为 新名"), sent)
        notify(both.copy(autoSend = false, rename = false), shared)
        assertEquals(3, inserted.size)
        assertEquals(1, sent.size)
    }

    @Test fun permissionLostWhilePreparingTextCancelsBothRoutes() {
        var active = true
        notify(both, local) { active.also { active = false } }
        active = true
        notify(both, shared) { active.also { active = false } }
        assertTrue(sent.isEmpty() && inserted.isEmpty())
    }

    @Test fun scopesRoundTripPerAccountAndRejectNonGroups() {
        val raw = both.save("", "self")
        val next = GroupActivityPolicy(local = setOf(other)).save(raw, "second")
        val key = XSettings.KEY_GROUP_ACTIVITY
        val exported = ConfigDocument.encode(mapOf(key to next), "wechat")
        val saved = ConfigDocument.decode(exported, "wechat")[key] as String
        assertEquals(both, GroupActivityPolicy.read(saved, "self"))
        assertNull(GroupActivityPolicy.read(saved, "second").route(shared))
        assertNull(GroupActivityPolicy.read(saved, "third").route(local))
        assertNull(GroupActivityPolicy.read("broken", "self").route(shared))
        assertNull(GroupActivityPolicy.read("{\"self\":\"not-a-policy\"}", "self").route(shared))
        assertThrows(IllegalArgumentException::class.java) {
            GroupActivityPolicy.validate(raw.replace(shared, "friend"))
        }
    }

    private fun source(vararg entries: Pair<String, String>): GroupActivity.Source {
        fun field(tag: Int, value: ByteArray) = byteArrayOf(tag.toByte(), value.size.toByte()) + value
        val data = java.io.ByteArrayOutputStream()
        for ((id, name) in entries) {
            data.write(field(10, field(10, id.toByteArray()) + field(18, name.toByteArray())))
        }
        return GroupActivity.Source(entries.joinToString(";") { it.first }, data.toByteArray())
    }

    @Test fun disabledEventsDoNotScheduleAnotherQuery() {
        val tracker = GroupActivityTracker(both.copy(rename = false))
        val self = "self" to ""
        tracker.inspect("self", local, source(self, "a" to "甲"))
        val result = tracker.inspect("self", local, source(self, "a" to "乙"))
        assertTrue(result.pending.isEmpty() && result.changes.isEmpty())
        val leave = tracker.inspect("self", local, source(self))
        assertEquals("乙", leave.pending.single().before)
        assertNull(GroupActivity.snapshot("self", "self;a;a", source(self, "a" to "乙").data))
        assertThrows(IllegalArgumentException::class.java) { both.copy(send = setOf("friend")).save("", "self") }
    }

    @Test fun changesConfirmedIndividuallyAndOnlyOnce() {
        val tracker = GroupActivityTracker()
        val self = "self" to ""
        val first = source(self, "alice" to "甲", "bob" to "乙")
        val left = source(self, "bob" to "乙")
        val renamed = source(self, "bob" to "新名", "other" to "")
        assertTrue(tracker.inspect("self", local, first).changes.isEmpty())
        val candidate = tracker.inspect("self", local, left)
        assertTrue(candidate.pending.isNotEmpty())
        val result = tracker.inspect("self", local, renamed, candidate.pending)
        assertEquals(listOf(GroupActivity.Change("alice", "甲", null)), result.changes)
        assertEquals(3, result.memberCount)
        assertEquals(listOf(changes.last()), result.pending)
        assertEquals(listOf(changes.last()), tracker.inspect("self", local, renamed, result.pending).changes)
        assertTrue(tracker.inspect("self", local, renamed).changes.isEmpty())
    }

    @Test fun temporaryLossAccountSwitchAndRepeatedLargeGroupUpdates() {
        val tracker = GroupActivityTracker()
        val members = Array(500) { "member$it" to "昵称$it" }
        val large = source(*members)
        val smaller = source(*members.dropLast(1).toTypedArray())
        tracker.inspect("member0", local, large)
        val candidate = tracker.inspect("member0", local, smaller)
        assertTrue(candidate.pending.isNotEmpty())
        assertTrue(tracker.inspect("member0", local, large, candidate.pending).changes.isEmpty())
        repeat(1000) {
            val same = GroupActivity.Source(large.members, large.data.copyOf())
            assertTrue(tracker.inspect("member0", local, same).changes.isEmpty())
        }
        assertTrue(tracker.inspect("member1", local, smaller).changes.isEmpty())
        assertTrue(tracker.inspect("member0", local, smaller).changes.isEmpty())
    }

    @Test fun variablesMatchTheTwoEvents() {
        val common = setOf("{nickname}", "{oldName}", "{group}", "{time}")
        assertEquals(common + "{memberCount}", GroupNotice.LEAVE.variables.keys)
        assertEquals(common + "{newName}", GroupNotice.RENAME.variables.keys)
        assertThrows(IllegalArgumentException::class.java) { GroupNotice.RENAME.validate("{memberCount}") }
        assertEquals(GroupNotice.RENAME, GroupActivity.Change("a", "甲", "").event)
        assertEquals(GroupNotice.LEAVE, GroupActivity.Change("a", "甲", null).event)
    }

    @Test fun templatePatternCanBeCompiledAndRendersSafely() {
        assertEquals("甲 将群昵称改为 乙",
                GroupNotice.RENAME.render(null, GroupActivity.Change("a", "甲", "乙"), 0,
                        { "08:00" }, { "群" }, { "甲" }))
        assertEquals("未设置 退群了",
                GroupNotice.LEAVE.render("{newName} 退群了", GroupActivity.Change("a", "甲", null), 0,
                        { "08:00" }, { "群" }, { "甲" }))
    }

    @Test fun templatesRoundTripWithSharedClockAndOnePassSubstitution() {
        val policy = both.copy(timeFormat = "yyyy-MM-dd HH:mm:ss",
                localTemplates = mapOf(GroupNotice.LEAVE to "本机 {time} {oldName}"),
                sendTemplates = mapOf(
                        GroupNotice.LEAVE to "{time} [{group}] {oldName} 退群了，剩 {memberCount} 人",
                        GroupNotice.RENAME to "{nickname} 在{group}将 {oldName} 改成 {newName}"))
        val key = XSettings.KEY_GROUP_ACTIVITY
        val bytes = ConfigDocument.encode(mapOf(key to policy.save("", "owner")), "wechat")
        val saved = GroupActivityPolicy.read(ConfigDocument.decode(bytes, "wechat")[key] as String, "owner")
        assertEquals(policy, saved)
        val now = LocalDateTime.of(2026, 5, 1, 8, 9, 7).atZone(ZoneId.systemDefault()).toEpochSecond()
        saved.deliver(local, changes, 38, { true }, { "公开昵称" }, inserted::add, sent::add, now)
        assertEquals(listOf("本机 2026-05-01 08:09:07 公开昵称", "乙 将群昵称改为 新名"), inserted)
        var groupsRead = 0
        saved.deliver(shared, changes + GroupActivity.Change("c", "丙", ""), 38, { true }, { id ->
            when (id) {
                shared -> { groupsRead++; "读书会" }
                "alice" -> "甲{time}"
                "bob" -> "乙{time}"
                "c" -> "小丙"
                else -> error("无需额外读取")
            }
        }, inserted::add, sent::add, now)
        assertEquals(1, groupsRead)
        assertEquals(listOf("2026-05-01 08:09:07 [读书会] 甲{time} 退群了，剩 38 人\n" +
                "乙{time} 在读书会将 乙 改成 新名\n小丙 在读书会将 丙 改成 未设置"), sent)
    }

    @Test fun missingLabelsBlankTemplatesAndDefaultTextUseSafeFallbacks() {
        val policy = both.copy(sendTemplates = mapOf(
                GroupNotice.LEAVE to "{group} {oldName} {nickname}", GroupNotice.RENAME to "   "))
        var calls = 0
        policy.deliver(shared, listOf(changes.first(), GroupActivity.Change("bob", "乙", "")),
                7, { true }, { calls++; "" }, inserted::add, sent::add)
        assertEquals(listOf("本群 有成员 有成员\n乙 清除了群昵称"), sent)
        assertEquals(2, calls)
    }

    @Test fun invalidOrPrivateTemplateFieldsCannotBeSavedOrImported() {
        for (bad in listOf("{newName}", "{remark}", "{wxid}", "{name}", "{date}", "{event}", "a".repeat(501))) {
            assertThrows(IllegalArgumentException::class.java) {
                both.copy(sendTemplates = mapOf(GroupNotice.LEAVE to bad)).save("", "self")
            }
        }
        assertThrows(IllegalArgumentException::class.java) { both.copy(timeFormat = "HH:mm'").save("", "self") }
        val raw = both.copy(sendTemplates = mapOf(GroupNotice.LEAVE to "{nickname}")).save("", "owner")
        val invalid = raw.replace("{nickname}", "{remark}")
        assertThrows(IllegalArgumentException::class.java) { GroupActivityPolicy.validate(invalid) }
        assertNull(GroupActivityPolicy.read(invalid, "owner").route(shared))
    }
}
