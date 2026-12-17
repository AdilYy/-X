package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStoreTest {
    @Test
    fun defaultsContainBuiltInTabsAndNoCustomTabs() {
        assertEquals(listOf("ALL", "UNREAD", "GROUP", "PRIVATE", "OFFICIAL"),
                ConversationStore.defaults().map { it.kind.name })
        assertTrue(ConversationStore.defaults().none { it.kind == ConversationKind.CUSTOM })
    }

    @Test
    fun normalizingGroupsKeepsOneOwnerAndBreaksParentCycles() {
        val groups = ConversationStore.normalizeGroups(listOf(
                ConversationGroup(id = "a", name = "A", parentId = "b", conversationIds = setOf("room")),
                ConversationGroup(id = "b", name = "B", parentId = "a", conversationIds = setOf("room"))
        ))
        assertEquals(1, groups.count { "room" in it.conversationIds })
        assertTrue(groups.all { it.parentId.isEmpty() || it.parentId != it.id })
    }

    @Test
    fun activeGroupIncludesDescendantMembershipAndLabeledChats() {
        val groups = listOf(
                ConversationGroup(id = "parent", name = "Parent"),
                ConversationGroup(id = "child", name = "Child", parentId = "parent", conversationIds = setOf("child-room"))
        )
        val labels = listOf(GroupChatLabel("label", "Friends", setOf("labeled-room")))
        val nested = groups[0].copy(labelIds = setOf("label"))
        assertEquals(setOf("child-room", "labeled-room"),
                ConversationStore.members(listOf(nested, groups[1]), "parent", labels))
    }

    @Test
    fun tabsAlwaysRetainAnAllEntry() {
        val tabs = ConversationStore.normalizeTabs(listOf(
                ConversationTab(id = "custom", name = "Pinned", kind = ConversationKind.CUSTOM)
        ))
        assertTrue(tabs.any { it.kind == ConversationKind.ALL })
        assertTrue(tabs.any { it.id == "custom" })
    }
}
