package com.x.host

import android.content.Context
import android.content.SharedPreferences

/** 微信当前登录账号的 wxid，取自宿主自己保存的登录信息。 */
object SelfAccount {

    /** 登录信息的存放位置与键名，按可靠性排序。 */
    private val SOURCES = listOf(
            "com.tencent.mm_preferences" to listOf("login_weixin_username"),
            "notify_key_pref_no_account" to listOf("login_weixin_username"),
            "login_info" to listOf(
                    "login_weixin_username",
                    "login_user_name",
                    "login_username"
            )
    )

    /** 当前账号 wxid；取不到返回空串。 */
    fun wxid(context: Context?): String {
        if (context == null) return ""
        return readCurrent { file, key ->
            val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            if (prefs.contains(key)) prefs.getString(key, null) else null
        }
    }

    /** 当前登录信息的变化监听。 */
    internal fun observe(context: Context, onChanged: () -> Unit): () -> Unit =
            observeCurrent({ context.getSharedPreferences(it, Context.MODE_PRIVATE) }, onChanged)

    internal fun observeCurrent(read: (String) -> SharedPreferences, onChanged: () -> Unit): () -> Unit {
        val sources = SOURCES.map { (file, keys) -> read(file) to keys }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { preferences, key ->
            if (sources.any { (source, keys) -> source === preferences && (key == null || key in keys) }) onChanged()
        }
        sources.forEach { (preferences, _) -> preferences.registerOnSharedPreferenceChangeListener(listener) }
        return { sources.forEach { (preferences, _) -> preferences.unregisterOnSharedPreferenceChangeListener(listener) } }
    }

    internal fun readCurrent(read: (String, String) -> String?): String = try {
        SOURCES.asSequence().flatMap { (file, keys) -> keys.asSequence().map { file to it } }
                .mapNotNull { (file, key) -> read(file, key) }
                .firstOrNull()?.trim().orEmpty()
    } catch (_: Exception) {
        ""
    }
}
