package com.x.ai

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.x.diagnostics.MemoryPreferences
import org.junit.Assert.*
import org.junit.Test

class AiContextStoreTest {
    private class MemoryContext : ContextWrapper(null) {
        private val files = HashMap<String, MemoryPreferences>()
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = files.getOrPut(name) { MemoryPreferences() }
        init { getSharedPreferences("com.tencent.mm_preferences", 0).edit().putString("login_weixin_username", "self").commit() }
    }

    @Test fun `上下文条数按预设保存并拒绝非预设值`() {
        val context = MemoryContext()
        val preferences = MemoryPreferences()
        val store = AiStore(context, preferences = preferences)
        assertEquals(100, store.replyContext())
        store.saveReply("self", setOf("alice"), "详细回复", 200)
        assertEquals(200, AiStore(context, preferences = preferences).replyContext())
        assertThrows(IllegalArgumentException::class.java) { store.saveReply("self", setOf("alice"), "", 0) }
        assertThrows(IllegalArgumentException::class.java) { store.saveReply("self", setOf("alice"), "", 250) }
        preferences.edit().putInt("reply_context", 250).commit()
        assertEquals(100, AiStore(context, preferences = preferences).replyContext())
    }

    @Test fun `清空单个会话和整个账号的起点持久保存且不改联系人要求`() {
        val context = MemoryContext()
        val preferences = MemoryPreferences()
        val store = AiStore(context, preferences = preferences)
        store.saveReply("self", setOf("alice", "bob"), "详细回复", 100)
        store.clearContext("self", "alice")
        assertTrue(AiStore(context, preferences = preferences).contextSince("self", "alice") > 0)
        assertEquals(0L, store.contextSince("self", "bob"))
        store.clearContext("self")
        assertTrue(store.contextSince("self", "bob") > 0)
        assertEquals(0L, store.contextSince("other", "bob"))
        assertEquals(setOf("alice", "bob"), store.contacts("self"))
        assertEquals("详细回复", store.prompt())
        assertThrows(IllegalArgumentException::class.java) { store.clearContext("other") }
    }
}
