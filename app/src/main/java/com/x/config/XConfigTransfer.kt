package com.x.config

import android.content.ContentResolver
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream

/** 配置的导出与导入。 */
object XConfigTransfer {

    /** 导出配置到文档。 */
    fun export(
            resolver: ContentResolver,
            preferences: SharedPreferences,
            uri: Uri,
            host: String,
            ai: JsonObject? = null,
            api: JsonObject? = null
    ): Int {
        val bytes = ConfigDocument.encode(preferences.all, host, ai, api)
        val stream = resolver.openOutputStream(uri, "wt") ?: error("无法打开配置文件")
        stream.use { it.write(bytes) }
        return ConfigDocument.decode(bytes, host).size
    }

    /** 从文档导入配置。 */
    fun importFrom(
            resolver: ContentResolver,
            preferences: SharedPreferences,
            uri: Uri,
            host: String,
            applySections: ((JsonObject?, JsonObject?) -> Unit)? = null
    ): Int {
        val stream = resolver.openInputStream(uri) ?: error("无法打开配置文件")
        val bytes = stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                require(output.size() + read <= ConfigDocument.MAX_BYTES) { "配置文件过大" }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
        val document = ConfigDocument.read(bytes, host)
        val editor = preferences.edit()
        for ((key, value) in document.settings) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is String -> editor.putString(key, value)
            }
        }
        check(editor.commit()) { "配置提交失败" }
        applySections?.invoke(document.ai, document.api)
        return document.settings.size
    }
}
