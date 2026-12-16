package com.x.feature.wechat

import com.x.config.ConfigDocument
import com.x.config.XSettings
import com.x.feature.AvatarTime
import org.junit.Assert.*
import org.junit.Test

class ChatDisplayTest {
    @Test fun avatarPosition() {
        assertEquals(64, AvatarTime.top(false, 20, 62, 12, 2, 80))
        assertEquals(6, AvatarTime.top(true, 20, 62, 12, 2, 80))
        assertEquals(0, AvatarTime.top(true, 0, 42, 12, 2, 60))
        assertEquals(48, AvatarTime.top(false, 14, 56, 12, 2, 60))
    }

    @Test fun rolesUseMemberIdsAndOwnerTakesPriority() {
        fun member(id: String, flag: Boolean): ByteArray {
            val data = byteArrayOf(10, 1) + id.toByteArray() + byteArrayOf(18, 1, 65) +
                    if (flag) byteArrayOf(24, 0x80.toByte(), 16) else byteArrayOf(24, 0)
            return byteArrayOf(10, data.size.toByte()) + data
        }
        val data = member("a", true) + member("b", true) + member("c", false)
        val roles = RoomRoles.parse("a", data)
        assertEquals(mapOf("a" to RoomBadge.OWNER, "b" to RoomBadge.ADMIN, "c" to RoomBadge.MEMBER), roles.members)
        assertNull(roles.members["d"])
        assertTrue(runCatching { RoomRoles.parse("a", data.copyOf(data.size - 1)) }.isFailure)
    }

    @Test fun onlyRealMentionsWithKnownOrder() {
        val text = "@小 明\u2005和@小 明\u2005来一下"
        val source = "<msgsource><atuserlist><![CDATA[other,owner]]></atuserlist></msgsource>"
        val hits = RoomRoles.highlights(text, source, "me", "owner")
        assertEquals(text.lastIndexOf('@'), hits.single().first.first)
        assertEquals("@小 明", text.substring(hits.single().first))
        assertEquals(2, RoomRoles.highlights(text, source, "other", "owner").size)
        assertTrue(RoomRoles.highlights(text, "", "me", "owner").isEmpty())
        assertTrue(RoomRoles.highlights("@小明 还有正文", "<atuserlist>me</atuserlist>", "me", "owner").isEmpty())
        assertTrue(RoomRoles.highlights(text + "@多余", source, "me", "owner").isEmpty())
    }

    @Test fun sourceValidationAndEscaping() {
        for (item in SourceLabel.presets) assertEquals(item, SourceLabel.parse(item.encoded))
        assertNull(SourceLabel.parse("bad|name"))
        assertNull(SourceLabel.parse("wx00020f3788b9b216| "))
        val xml = SourceLabel("wx00020f3788b9b216", "A&B").xml("<title>你好&")
        assertTrue(xml.contains("<title>&lt;title&gt;你好&amp;</title>"))
        assertTrue(xml.contains("<appname>A&amp;B</appname>"))
        assertFalse(SourceLabel.plain("@张三 你好"))
        assertFalse(SourceLabel.plain("a".repeat(2049)))
        assertFalse(SourceLabel.plain(" "))
        assertTrue(SourceLabel.plain("早上好\n今天见"))
    }

    @Test fun backupSeparatesHosts() {
        val common = mapOf(XSettings.KEY_TIME_POSITION to "above")
        val values = common + mapOf(XSettings.KEY_SOURCE_LABEL to SourceLabel.presets.first().encoded,
                WeChatFeatures.ROOM_BADGES.configKey to true, WeChatFeatures.ROOM_MENTIONS.configKey to true,
                WeChatFeatures.CHAT_SOURCE.configKey to false, WeChatFeatures.MOMENTS_SOURCE.configKey to true)
        assertEquals(values, ConfigDocument.decode(ConfigDocument.encode(values, "wechat"), "wechat"))
        assertEquals(common, ConfigDocument.decode(ConfigDocument.encode(values, "qq"), "qq"))
    }
}

@Suppress("UNUSED_PARAMETER")
class AppTextSenderTest {
    class Parsed(val xml: String) {
        companion object {
            @JvmStatic fun parse(xml: String) = Parsed(xml)
        }
    }
    class Address(val id: Long, val room: String)
    companion object {
        @JvmStatic fun old(msg: Parsed, app: String, label: String, room: String, path: String,
                           thumb: ByteArray?, key: String, extra: String, source: String, id: Long) = Unit
        @JvmStatic fun recent(msg: Parsed, app: String, label: String, room: String, path: String,
                              thumb: ByteArray?, key: String, extra: String, source: String,
                              address: Address, flag: Boolean, suffix: String) = Unit
    }

    @Test fun prepareBothHostSignaturesWithoutCallingTransport() {
        val label = SourceLabel.presets.first()
        for (name in listOf("old", "recent")) {
            val method = javaClass.declaredMethods.single { it.name == name }
            val sender = AppTextSender(method)
            val args = sender.prepare("room", "A&B", label)
            assertEquals(label.xml("A&B"), (args.first() as Parsed).xml)
            assertEquals(label.id, args[1])
            assertEquals(label.name, args[2])
            assertEquals("room", args[3])
            assertNull(args[5])
            if (name == "old") assertEquals(0L, args[9])
            else assertEquals("room", (args[9] as Address).room)
        }
    }
}
