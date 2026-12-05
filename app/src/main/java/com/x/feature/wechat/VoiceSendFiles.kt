package com.x.feature.wechat

import java.io.File
import java.io.IOException

/** 语音专属目标文件的完整复制与失败清理。 */
internal object VoiceSendFiles {
    fun copy(source: File, target: File, vfsCopy: () -> Long, plainFallback: Boolean,
             claimTarget: () -> Unit = {}) {
        if (plainFallback && (!source.isFile || source.length() <= 0L)) {
            throw IOException("语音源文件不可用")
        }
        if (source.canonicalFile == target.canonicalFile) throw IOException("语音源和目标相同")
        if (target.exists()) throw IOException("语音目标已存在")
        val parent = target.parentFile ?: throw IOException("语音目标目录不可用")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("语音目标目录创建失败")
        val size = if (plainFallback) source.length() else -1L
        claimTarget()
        val copied = runCatching(vfsCopy).getOrDefault(-1L)
        if (copied < 0L) {
            if (!plainFallback) throw IOException("宿主语音复制失败")
            source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        }
        if (plainFallback &&
                (size <= 0L || source.length() != size || !target.isFile || target.length() != size)) {
            throw IOException("语音复制结果不完整")
        }
        if (!plainFallback && copied <= 0L) throw IOException("宿主语音复制结果为空")
    }
}
