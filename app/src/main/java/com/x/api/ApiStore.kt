package com.x.api

import android.content.Context
import android.content.SharedPreferences
import com.x.ai.AiCredentialCipher
import com.x.ai.AndroidKeyStoreAiCredentialCipher
import com.x.config.XConfig
import com.x.data.XDataStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 通用接口及敏感参数的私有存储。 */
internal class ApiStore(
        context: Context,
        private val cipher: AiCredentialCipher = AndroidKeyStoreAiCredentialCipher(),
        private val preferences: SharedPreferences = XDataStore.preferences(
                context.applicationContext, XConfig.AI_DATA_NAMESPACE)
) {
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
    fun exportConfig(): JsonObject = buildJsonObject {
        put("defaultProfileId", defaultId())
        put("profiles", Json.parseToJsonElement(ApiJson.format.encodeToString(profiles())))
    }
    @Synchronized fun importConfig(root: JsonObject): Int {
        val editor = preferences.edit()
        val count = stageImport(root, editor)
        check(editor.commit()) { "通用接口配置导入失败" }
        return count
    }

    fun stageImport(root: JsonObject, editor: SharedPreferences.Editor): Int {
        val array = root["profiles"] as? JsonArray ?: error("通用接口列表格式错误")
        require(array.isNotEmpty()) { "通用接口列表为空" }
        val rows = array.map { element ->
            runCatching { ApiJson.format.decodeFromJsonElement<ApiProfile>(element) }
                    .getOrElse { throw IllegalArgumentException("通用接口配置格式错误", it) }
        }
        require(rows.size <= 30) { "最多保存 30 个接口" }
        require(rows.map { it.id }.distinct().size == rows.size) { "接口标识重复" }
        require(rows.map { it.name.trim().lowercase() }.distinct().size == rows.size) { "接口名称重复" }
        rows.forEach { it.validate() }
        val usable = rows.filter { it.enabled }.map { it.id }
        val selected = root["defaultProfileId"]?.jsonPrimitive?.content.orEmpty().takeIf { it in usable }
                ?: usable.firstOrNull().orEmpty()
        val encrypted = rows.map(::encrypt)
        editor.putString("profiles", ApiJson.format.encodeToString(encrypted))
                .putString(DEFAULT_KEY, selected)
        return rows.size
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
        check(preferences.edit().putString("profiles", ApiJson.format.encodeToString(rows.map(::encrypt))).commit()) {
            "接口配置保存失败"
        }
    }
    private fun encrypt(row: ApiProfile): ApiProfile = row.copy(parameters = row.parameters.map { field ->
        if (field.secret && field.value.isNotEmpty()) field.copy(value = cipher.encrypt(field.value)) else field
    })
    private companion object { const val DEFAULT_KEY = "default_profile" }
}
