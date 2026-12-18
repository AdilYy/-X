package com.x.feature.wechat

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** `.js` 文本以及 name/source JSON 单项或列表格式的导入解析器。 */
internal object ScriptPluginImport {
    const val MAX_IMPORT_BYTES = 2 * 1024 * 1024

    fun parse(fileName: String, input: String): List<ScriptPlugin> {
        val text = input.removePrefix("\uFEFF").trim()
        require(text.isNotEmpty()) { "脚本文件为空" }
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "脚本文件超过 2 MiB" }

        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val baseName = safeName.substringBeforeLast('.', safeName).trim()
                .ifEmpty { "导入脚本" }.take(ScriptPluginRules.MAX_NAME_LENGTH)
        val extension = safeName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val json = extension == "json" ||
                (extension !in setOf("js", "mjs", "txt") && text.firstOrNull() in setOf('{', '['))
        val imported = if (json) parseJson(text, baseName) else {
            listOf(ScriptPlugin(name = baseName, source = text))
        }
        require(imported.isNotEmpty()) { "JSON 文件中没有脚本" }
        imported.forEach { require(it.source.isNotBlank()) { "脚本代码不能为空" } }
        return imported.map { ScriptPluginRules.normalize(listOf(it)).single() }
    }

    fun append(existing: List<ScriptPlugin>, imported: List<ScriptPlugin>): List<ScriptPlugin> {
        require(existing.size + imported.size <= ScriptPluginRules.MAX_PLUGINS) {
            "导入后脚本总数不能超过 ${ScriptPluginRules.MAX_PLUGINS} 个"
        }
        val normalizedExisting = ScriptPluginRules.normalize(existing)
        val usedNames = normalizedExisting.mapTo(HashSet()) { it.name.lowercase(Locale.ROOT) }
        val additions = imported.map { ScriptPluginRules.normalize(listOf(it)).single() }
                .map { plugin ->
                    var name = plugin.name.take(ScriptPluginRules.MAX_NAME_LENGTH)
                    var suffix = 2
                    while (!usedNames.add(name.lowercase(Locale.ROOT))) {
                        val marker = " ($suffix)"
                        name = plugin.name.take(ScriptPluginRules.MAX_NAME_LENGTH - marker.length).trimEnd() + marker
                        suffix++
                    }
                    plugin.copy(id = UUID.randomUUID().toString(), name = name, enabled = false)
                }
        return ScriptPluginRules.normalize(normalizedExisting + additions)
    }

    private fun parseJson(text: String, fallbackName: String): List<ScriptPlugin> {
        return when (text.first()) {
            '[' -> JSONArray(text).toPluginList(fallbackName)
            '{' -> {
                val root = JSONObject(text)
                val list = root.optJSONArray("plugins") ?: root.optJSONArray("scripts")
                if (list != null) list.toPluginList(fallbackName)
                else listOf(root.toPlugin(fallbackName))
            }
            else -> error("不支持的脚本 JSON 格式")
        }
    }

    private fun JSONArray.toPluginList(fallbackName: String): List<ScriptPlugin> =
            (0 until length()).map { index ->
                val item = optJSONObject(index) ?: error("JSON 第 ${index + 1} 项不是脚本对象")
                item.toPlugin("$fallbackName ${index + 1}")
            }

    private fun JSONObject.toPlugin(fallbackName: String): ScriptPlugin {
        val name = optString("name").trim().ifEmpty { fallbackName }
        val source = (opt("source") as? String) ?: (opt("code") as? String)
                ?: error("JSON 脚本缺少 source 字段")
        return ScriptPlugin(name = name, source = source, enabled = false)
    }
}
