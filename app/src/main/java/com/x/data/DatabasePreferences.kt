package com.x.data

import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArraySet

/** 数据库中的分区键值数据。 */
internal class DatabasePreferences(
        private val database: SQLiteDatabase,
        private val namespace: String
) : SharedPreferences {
    private val listeners = CopyOnWriteArraySet<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> {
        val values = linkedMapOf<String, Any>()
        database.rawQuery("SELECT key, kind, value FROM module_preferences WHERE namespace = ?",
                arrayOf(namespace)).use { cursor ->
            while (cursor.moveToNext()) {
                val value = cursor.getString(2)
                values[cursor.getString(0)] = when (cursor.getString(1)) {
                    "boolean" -> value.toBooleanStrict()
                    "int" -> value.toInt()
                    "long" -> value.toLong()
                    "float" -> value.toFloat()
                    "set" -> JSONArray(value).let { array ->
                        (0 until array.length()).map { array.getString(it) }.toSet()
                    }
                    else -> value
                }
            }
        }
        return values
    }

    internal fun <T> transaction(block: () -> T): T {
        database.beginTransaction()
        try {
            val result = block()
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    internal fun stringsWithPrefix(prefix: String): Map<String, String> {
        val values = linkedMapOf<String, String>()
        database.rawQuery(
                "SELECT key, value FROM module_preferences WHERE namespace = ? AND key GLOB ?",
                arrayOf(namespace, "$prefix*"))
                .use { cursor ->
                    while (cursor.moveToNext()) values[cursor.getString(0)] = cursor.getString(1)
                }
        return values
    }

    internal fun deletePrefix(prefix: String) {
        database.delete("module_preferences", "namespace = ? AND key GLOB ?", arrayOf(namespace, "$prefix*"))
    }

    internal fun putString(key: String, value: String?) {
        if (value == null) {
            database.delete("module_preferences", "namespace = ? AND key = ?", arrayOf(namespace, key))
        } else {
            database.execSQL("INSERT OR REPLACE INTO module_preferences(namespace,key,kind,value) VALUES(?,?,?,?)",
                    arrayOf(namespace, key, "string", value))
        }
    }

    private fun value(key: String?): String? = database.rawQuery(
            "SELECT value FROM module_preferences WHERE namespace = ? AND key = ?",
            arrayOf(namespace, key)).use { if (it.moveToFirst()) it.getString(0) else null }

    override fun getString(key: String?, defValue: String?): String? = value(key) ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            value(key)?.let { text ->
                JSONArray(text).let { array ->
                    (0 until array.length()).map { array.getString(it) }.toMutableSet()
                }
            } ?: defValues?.toMutableSet()
    override fun getInt(key: String?, defValue: Int): Int = value(key)?.toInt() ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = value(key)?.toLong() ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = value(key)?.toFloat() ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            value(key)?.toBooleanStrict() ?: defValue
    override fun contains(key: String?): Boolean = value(key) != null
    override fun edit(): SharedPreferences.Editor = Editor()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        if (listener != null) listeners.add(listener)
    }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
        listeners.remove(listener)
    }

    private inner class Editor : SharedPreferences.Editor {
        private val changes = linkedMapOf<String, Any?>()
        private var cleared = false
        private fun put(key: String?, value: Any?): SharedPreferences.Editor = apply {
            requireNotNull(key)
            changes[key] = value
        }
        override fun putString(key: String?, value: String?) = put(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values?.toSet())
        override fun putInt(key: String?, value: Int) = put(key, value)
        override fun putLong(key: String?, value: Long) = put(key, value)
        override fun putFloat(key: String?, value: Float) = put(key, value)
        override fun putBoolean(key: String?, value: Boolean) = put(key, value)
        override fun remove(key: String?) = put(key, null)
        override fun clear(): SharedPreferences.Editor = apply { cleared = true }
        override fun commit(): Boolean {
            return try {
                database.beginTransaction()
                try {
                    if (cleared) database.delete("module_preferences", "namespace = ?", arrayOf(namespace))
                    for ((key, value) in changes) {
                        if (value == null) {
                            database.delete("module_preferences", "namespace = ? AND key = ?", arrayOf(namespace, key))
                        } else {
                            val kind = when (value) {
                                is Boolean -> "boolean"
                                is Int -> "int"
                                is Long -> "long"
                                is Float -> "float"
                                is Set<*> -> "set"
                                else -> "string"
                            }
                            val text = if (value is Set<*>) JSONArray(value.toList()).toString() else value.toString()
                            database.execSQL("INSERT OR REPLACE INTO module_preferences(namespace,key,kind,value) VALUES(?,?,?,?)",
                                    arrayOf(namespace, key, kind, text))
                        }
                    }
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
                for (key in changes.keys) for (listener in listeners) {
                    listener.onSharedPreferenceChanged(this@DatabasePreferences, key)
                }
                true
            } catch (error: Exception) {
                com.x.core.XLog.w("X/Data", "键值数据写入失败：${com.x.core.XLog.errorType(error)}")
                false
            }
        }
        override fun apply() { commit() }
    }
}
