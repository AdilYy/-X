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
        val count = ConfigDocument.decode(bytes, host).size
        val stream = resolver.openOutputStream(uri, "wt") ?: error("无法打开配置文件")
        stream.use { it.write(bytes) }
        return count
    }

    /** 从文档导入配置。 */
    fun importFrom(
            resolver: ContentResolver,
            preferences: SharedPreferences,
            uri: Uri,
            host: String,
            commitSections: (JsonObject?, JsonObject?, () -> Unit) -> Unit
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
        return applySettings(preferences, document.settings) { save ->
            commitSections(document.ai, document.api, save)
        }
    }

    /** 接口事务失败时恢复此次覆盖的设置。 */
    @Synchronized
    internal fun applySettings(preferences: SharedPreferences, settings: Map<String, Any>,
                               transaction: (() -> Unit) -> Unit): Int {
        val previous = preferences.all
        val changed = settings.filter { (key, value) -> previous[key] != value }
        fun write(values: Map<String, *>) {
            if (changed.isEmpty()) return
            val editor = preferences.edit()
            for (key in changed.keys) {
                when (val value = values[key]) {
                    null -> editor.remove(key)
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                    else -> error("配置类型错误")
                }
            }
            check(editor.commit()) { "配置提交失败" }
        }
        var attempted = false
        try {
            transaction {
                attempted = true
                write(changed)
            }
            check(attempted) { "导入未完成" }
        } catch (failure: Throwable) {
            if (attempted) try {
                write(previous)
            } catch (restore: Throwable) {
                failure.addSuppressed(restore)
                throw IllegalStateException("导入失败，原配置恢复未确认，请检查存储空间", failure)
            }
            throw failure
        }
        return settings.size
    }
}
