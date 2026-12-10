package com.x.api

import android.content.Context
import com.x.ai.AiCredentialCipher
import com.x.ai.AndroidKeyStoreAiCredentialCipher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement

/** 通用接口及敏感参数的私有存储。 */
internal class ApiStore(context: Context, private val cipher: AiCredentialCipher = AndroidKeyStoreAiCredentialCipher()) {
    private val preferences = context.applicationContext.getSharedPreferences("x_api_private", Context.MODE_PRIVATE)
    fun snapshot(): String = preferences.getString("profiles", "[]").orEmpty()
    /** 逐条解析，单条配置无法识别时只丢这一条，不影响其余接口。 */
    fun profiles(): List<ApiProfile> {
        val array = runCatching { Json.parseToJsonElement(snapshot()) as? JsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { element -> runCatching { ApiJson.format.decodeFromJsonElement<ApiProfile>(element) }.getOrNull() }
                .map { profile ->
                    profile.copy(parameters = profile.parameters.map { field ->
                        if (field.secret && field.value.isNotEmpty()) field.copy(value = runCatching { cipher.decrypt(field.value) }
                                .getOrDefault("")) else field
                    })
                }
    }
    /** 自动生成不重复的新接口名称。 */
    fun nextName(): String {
        val names = profiles().map { it.name.trim() }.toSet()
        if ("新接口" !in names) return "新接口"
        var index = 2
        while ("新接口 $index" in names) index++
        return "新接口 $index"
    }
    fun defaultId(): String = preferences.getString(DEFAULT_KEY, "").orEmpty()
    fun select(id: String) {
        require(profiles().any { it.id == id && it.enabled }) { "请先启用该接口" }
        check(preferences.edit().putString(DEFAULT_KEY, id).commit()) { "接口选择保存失败" }
    }
    @Synchronized fun setEnabled(ids: Set<String>) {
        val rows = profiles()
        val next = rows.map { it.copy(enabled = it.id in ids) }
        if (next == rows) return
        write(next); normalizeDefault(next)
    }
    @Synchronized fun save(profile: ApiProfile) {
        profile.validate()
        val rows = profiles()
        require(rows.size < 30 || rows.any { it.id == profile.id }) { "最多保存 30 个接口" }
        require(rows.none { it.id != profile.id && it.name.trim().equals(profile.name.trim(), ignoreCase = true) }) {
            "已有同名接口「${profile.name.trim()}」，请换一个名称"
        }
        val next = rows.filterNot { it.id == profile.id } + profile
        write(next); normalizeDefault(next)
    }
    @Synchronized fun delete(id: String) {
        val rows = profiles()
        if (rows.none { it.id == id }) return
        val next = rows.filterNot { it.id == id }
        write(next); normalizeDefault(next)
    }
    /** 默认接口必须指向已启用的接口，失配时回退到第一个启用项。 */
    private fun normalizeDefault(rows: List<ApiProfile>) {
        val usable = rows.filter { it.enabled }.map { it.id }
        if (defaultId() in usable) return
        check(preferences.edit().putString(DEFAULT_KEY, usable.firstOrNull().orEmpty()).commit()) { "默认接口保存失败" }
    }
    private fun write(rows: List<ApiProfile>) {
        val encrypted = rows.map { row -> row.copy(parameters = row.parameters.map { field ->
            if (field.secret && field.value.isNotEmpty()) field.copy(value = cipher.encrypt(field.value)) else field
        }) }
        check(preferences.edit().putString("profiles", ApiJson.format.encodeToString(encrypted)).commit()) { "接口配置保存失败" }
    }
    private companion object { const val DEFAULT_KEY = "default_profile" }
}
