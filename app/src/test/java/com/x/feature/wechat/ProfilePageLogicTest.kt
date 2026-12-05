package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilePageLogicTest {

    @Test
    fun readsRoomAndMemberFromGroupMemberProfile() {
        val extras = mapOf("Contact_ChatRoomId" to "123@chatroom", "Contact_User" to "wxid_member")
        assertEquals("123@chatroom", ProfilePageLogic.room(extras))
        assertEquals("wxid_member", ProfilePageLogic.member(extras))
        assertTrue(ProfilePageLogic.isGroupMember(extras))
    }

    @Test
    fun friendProfileHasNoRoom() {
        val extras = mapOf("Contact_User" to "wxid_friend")
        assertEquals("", ProfilePageLogic.room(extras))
        assertEquals("wxid_friend", ProfilePageLogic.member(extras))
        assertFalse(ProfilePageLogic.isGroupMember(extras))
    }

    @Test
    fun roomFallsBackToChatUser() {
        val extras = mapOf("Chat_User" to "456@chatroom", "Contact_User" to "wxid_member")
        assertEquals("456@chatroom", ProfilePageLogic.room(extras))
        assertTrue(ProfilePageLogic.isGroupMember(extras))
    }

    @Test
    fun memberSkipsRoomIds() {
        val extras = mapOf("Contact_ChatRoomId" to "123@chatroom", "Contact_User" to "789@chatroom")
        assertEquals("", ProfilePageLogic.member(extras))
        assertFalse(ProfilePageLogic.isGroupMember(extras))
    }

    @Test
    fun recognizesImChatroom() {
        assertTrue(ProfilePageLogic.isRoom("123@im.chatroom"))
        assertFalse(ProfilePageLogic.isRoom("wxid_friend"))
    }

    @Test
    fun emptyExtrasYieldNothing() {
        assertFalse(ProfilePageLogic.isGroupMember(emptyMap()))
        assertEquals("", ProfilePageLogic.member(emptyMap()))
        assertEquals("", ProfilePageLogic.room(emptyMap()))
    }
}
