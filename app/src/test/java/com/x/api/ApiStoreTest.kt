package com.x.api

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.x.ai.AiCredentialCipher
import com.x.diagnostics.MemoryPreferences
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class ApiStoreTest {
    private class MemoryContext : ContextWrapper(null) {
        private val files = HashMap<String, MemoryPreferences>()
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = files.getOrPut(name) { MemoryPreferences() }
    }
    private val cipher = object : AiCredentialCipher {
        override fun encrypt(value: String): String = Base64.getEncoder().encodeToString(value.toByteArray())
        override fun decrypt(value: String): String = String(Base64.getDecoder().decode(value))
    }

    private fun store(context: Context = MemoryContext(), preferences: SharedPreferences = MemoryPreferences()) =
            ApiStore(context, cipher, preferences)
    @Test fun multipleSecretFieldsSurviveEditingWithoutPlaintextStorage() {
        val store = store()
        val profile = ApiProfile(address = "https://example.com/tts", parameters = listOf(
                ApiParameter(name = "token", value = "first-private", secret = true), ApiParameter(name = "secret", value = "second-private", secret = true)))
        store.save(profile)
        assertFalse(store.snapshot().contains("first-private")); assertFalse(store.snapshot().contains("second-private"))
        store.save(store.profiles().single().copy(name = "已修改名称"))
        assertEquals(listOf("first-private", "second-private"), store.profiles().single().parameters.map { it.value })
    }
    @Test fun serviceSelectionAndDeletionKeepIndependentFields() {
        val store = store()
        val first = ApiProfile(name = "第一个", address = "https://example.com/first", parameters = listOf(ApiParameter(name = "tone", value = "1")))
        val second = ApiProfile(name = "第二个", address = "https://example.com/second")
        store.save(first); store.save(second)
        assertEquals(first.id, store.defaultId())
        store.select(second.id)
        assertTrue(store.profiles().single { it.id == second.id }.parameters.isEmpty())
        store.delete(second.id)
        val fallback = store.profiles().single { it.id == store.defaultId() }
        assertEquals(first.id, fallback.id); assertEquals("tone", fallback.parameters.single().name)
    }
    @Test fun duplicateNamesAreRejectedWhileEditingKeepsItsOwnName() {
        val store = store()
        store.save(ApiProfile(name = "语音合成", address = "https://example.com/a"))
        assertTrue(runCatching { store.save(ApiProfile(name = " 语音合成 ", address = "https://example.com/b")) }.isFailure)
        store.save(store.profiles().single().copy(address = "https://example.com/c"))
        assertEquals(1, store.profiles().size)
    }
    @Test fun unreadableProfileDoesNotBreakTheRest() {
        val preferences = MemoryPreferences()
        preferences.edit().putString("profiles",
                """[{"id":"a","name":"旧接口","address":"https://example.com/x","method":"GET","parameters":[
{"id":"p","name":"text","location":"QUERY","type":"TEXT","source":"MESSAGE","value":""}]},
{"id":"b","name":"可用接口","address":"https://example.com/y","method":"GET","parameters":[]}]""").commit()
        val store = store(preferences = preferences)
        assertEquals(listOf("可用接口"), store.profiles().map { it.name })
    }
    @Test fun disablingProfilesMovesDefaultToAnEnabledOne() {
        val store = store()
        val first = ApiProfile(name = "第一个", address = "https://example.com/a")
        val second = ApiProfile(name = "第二个", address = "https://example.com/b")
        store.save(first); store.save(second)
        assertEquals(first.id, store.defaultId())
        store.setEnabled(setOf(second.id))
        assertEquals(second.id, store.defaultId())
        assertEquals("第二个", store.profiles().single { it.id == second.id }.name)
        assertTrue(runCatching { store.select(first.id) }.isFailure)
        store.setEnabled(emptySet())
        assertTrue(store.profiles().none { it.enabled })
    }
    @Test fun savingOtherProfilesKeepsTheChosenDefault() {
        val store = store()
        val first = ApiProfile(name = "第一个", address = "https://example.com/a")
        store.save(first)
        assertEquals(first.id, store.defaultId())
        val second = ApiProfile(name = "第二个", address = "https://example.com/b")
        store.save(second)
        assertEquals(first.id, store.defaultId())
        store.save(second.copy(enabled = false))
        assertEquals(first.id, store.defaultId())
    }
    @Test fun brokenSecretOnlyClearsItsOwnValue() {
        val preferences = MemoryPreferences()
        val store = store(preferences = preferences)
        store.save(ApiProfile(name = "接口", address = "https://example.com/a", parameters = listOf(
                ApiParameter(name = "token", value = "private", secret = true), ApiParameter(name = "q", value = "x"))))
        val broken = store.snapshot().replace(Base64.getEncoder().encodeToString("private".toByteArray()), "###")
        preferences.edit().putString("profiles", broken).commit()
        val rows = store.profiles()
        assertEquals(1, rows.size)
        assertEquals("", rows.single().parameters.first { it.name == "token" }.value)
        assertEquals("x", rows.single().parameters.first { it.name == "q" }.value)
    }
    @Test fun `配置导出包含接口密钥并恢复默认接口`() {
        val source = store()
        val first = ApiProfile(name = "第一个", address = "https://example.com/a", parameters = listOf(
                ApiParameter(name = "token", value = "plain-secret", secret = true)))
        source.save(first)
        val second = ApiProfile(name = "第二个", address = "https://example.com/b")
        source.save(second)
        source.select(second.id)
        val document = source.exportConfig()
        assertTrue(document.toString().contains("plain-secret"))

        val target = store()
        assertEquals(2, target.importConfig(document))
        assertEquals(second.id, target.defaultId())
        assertEquals("plain-secret", target.profiles().single { it.id == first.id }.parameters.single().value)
        assertFalse(target.snapshot().contains("plain-secret"))
    }

    @Test fun templateImportEnablesProfile() {
        val template = ApiTemplate(profile = ApiProfile(name = "语音", address = "https://example.com/a", enabled = false)).encode()
        assertTrue(ApiTemplate.decode(template).enabled)
    }
    @Test fun newNamesIncrementUntilUnique() {
        val store = store()
        assertEquals("新接口", store.nextName())
        store.save(ApiProfile(name = "新接口", address = "https://example.com/a"))
        assertEquals("新接口 2", store.nextName())
        store.save(ApiProfile(name = "新接口 2", address = "https://example.com/b"))
        assertEquals("新接口 3", store.nextName())
    }
}
