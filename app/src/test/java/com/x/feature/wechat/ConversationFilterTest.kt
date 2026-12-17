package com.x.feature.wechat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationFilterTest {
    @Test
    fun unreadFilterCountsMutedUnread() {
        val filter = ConversationFilter(setOf(ConversationKind.UNREAD))
        assertTrue(filter.accepts("friend", 0, 1, false))
        assertFalse(filter.accepts("friend", 0, 0, false))
    }

    @Test
    fun conversationKindsSeparateGroupsPrivateAndOfficialAccounts() {
        val groups = ConversationFilter(setOf(ConversationKind.GROUP))
        val private = ConversationFilter(setOf(ConversationKind.PRIVATE))
        val official = ConversationFilter(setOf(ConversationKind.OFFICIAL))
        assertTrue(groups.accepts("room@chatroom", 0, 0, false))
        assertFalse(groups.accepts("friend", 0, 0, false))
        assertTrue(private.accepts("friend", 0, 0, false))
        assertFalse(private.accepts("gh_brand", 0, 0, true))
        assertTrue(official.accepts("gh_brand", 0, 0, true))
    }

    @Test
    fun customMembershipAndSystemConversationHandling() {
        val custom = ConversationFilter(emptySet(), setOf("friend", "fmessage"))
        assertTrue(custom.accepts("friend", 0, 0, false))
        assertTrue(custom.accepts("fmessage", 0, 0, false))
        assertFalse(ConversationFilter(emptySet()).accepts("fmessage", 1, 0, false))
    }
}
