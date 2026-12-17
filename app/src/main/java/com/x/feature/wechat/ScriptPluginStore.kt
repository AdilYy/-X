package com.x.feature.wechat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 本地脚本插件。 */
data class ScriptPlugin(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val enabled: Boolean = false,
        val source: String
)

/** 脚本插件校验。 */
object ScriptPluginRules {
    const val MAX_PLUGINS = 20
    const val MAX_NAME_LENGTH = 32
    const val MAX_SOURCE_LENGTH = 32_768

    fun normalize(values: List<ScriptPlugin>): List<ScriptPlugin> {
        require(values.size <= MAX_PLUGINS) { "脚本插件最多保存 $MAX_PLUGINS 个" }
        val ids = HashSet<String>()
        val names = HashSet<String>()
        return values.mapNotNull { plugin ->
            val id = plugin.id.trim().ifEmpty { UUID.randomUUID().toString() }
            val name = plugin.name.trim().take(MAX_NAME_LENGTH)
            require(plugin.source.length <= MAX_SOURCE_LENGTH) { "脚本代码超过 $MAX_SOURCE_LENGTH 个字符" }
            if (name.isEmpty()) return@mapNotNull null
            require(ids.add(id)) { "脚本 ID 重复" }
            require(names.add(name.lowercase(java.util.Locale.ROOT))) { "脚本名称重复" }
            plugin.copy(id = id, name = name)
        }
    }
}

/** 脚本插件账号分区存储。 */
object ScriptPluginStore {
    const val NAMESPACE = "x_script_plugins"
    private const val KEY_PLUGINS = "plugins"

    fun load(context: Context): List<ScriptPlugin> {
        return load(context, AccountData.key(context))
    }

    internal fun load(context: Context, account: String): List<ScriptPlugin> {
        val prefs = AccountData.preferences(context, NAMESPACE, account)
        val raw = prefs.getString(KEY_PLUGINS, "[]").orEmpty()
        return runCatching {
            val array = JSONArray(raw)
            ScriptPluginRules.normalize((0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                ScriptPlugin(
                        id = item.optString("id"),
                        name = item.optString("name"),
                        enabled = item.optBoolean("enabled", false),
                        source = item.optString("source")
                )
            })
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, plugins: List<ScriptPlugin>) {
        save(context, AccountData.key(context), plugins)
    }

    internal fun save(context: Context, account: String, plugins: List<ScriptPlugin>) {
        require(account.isNotBlank() && AccountData.key(context) == account) { "当前登录账号已变化" }
        val normalized = ScriptPluginRules.normalize(plugins)
        val value = JSONArray().apply {
            normalized.forEach { plugin ->
                put(JSONObject().put("id", plugin.id).put("name", plugin.name)
                        .put("enabled", plugin.enabled).put("source", plugin.source))
            }
        }.toString()
        check(AccountData.preferences(context, NAMESPACE, account).edit().putString(KEY_PLUGINS, value).commit()) {
            "脚本插件保存失败"
        }
        ScriptPluginRuntime.invalidate()
    }
}
