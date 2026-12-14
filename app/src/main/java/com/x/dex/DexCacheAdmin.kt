package com.x.dex

import android.content.Context
import com.x.core.XLog
import java.io.File

/** 适配缓存的占用统计与清理。 */
object DexCacheAdmin {

    private const val TAG = "X/Dex"

    /** 原生库解压目录。 */
    private val NATIVE_DIRS = listOf("dexkit", "dexsql")

    /** 缓存占用：描述符缓存文件加解出来的原生库。 */
    fun sizeBytes(context: Context, hostId: String): Long {
        val values = com.x.data.XDataStore.preferences(context, DexCacheScope.prefsName(hostId)).all
        return values.entries.sumOf { (key, value) ->
            key.toByteArray(Charsets.UTF_8).size.toLong() +
                    value.toString().toByteArray(Charsets.UTF_8).size
        } + NATIVE_DIRS.sumOf { dirSize(File(context.cacheDir, it)) }
    }

    /** 清空描述符缓存与原生库缓存，宿主下次启动会重新扫描。 */
    fun clear(context: Context, hostId: String): Boolean {
        var cleared = try {
            com.x.data.XDataStore.preferences(context, DexCacheScope.prefsName(hostId))
                    .edit().clear().commit()
        } catch (t: Throwable) {
            XLog.w(TAG, "清理描述符缓存失败：${t.message}")
            false
        }
        for (name in NATIVE_DIRS) {
            try {
                val directory = File(context.cacheDir, name)
                if (directory.exists() && !directory.deleteRecursively()) cleared = false
            } catch (t: Throwable) {
                XLog.w(TAG, "清理 $name 原生库失败：${t.message}")
                cleared = false
            }
        }
        return cleared
    }

    private fun dirSize(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        for (file in files) {
            total += if (file.isDirectory) dirSize(file) else file.length()
        }
        return total
    }
}
