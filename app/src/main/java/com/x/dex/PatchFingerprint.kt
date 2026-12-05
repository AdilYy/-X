package com.x.dex

import java.io.File

/** 补丁指纹。 */
object PatchFingerprint {

    /** 计算指纹。 */
    fun of(tinker: File): String = try {
        val builder = StringBuilder()
        val entries = tinker.listFiles()
        if (entries != null) {
            val patches = entries
                    .filter { it.isDirectory && it.name.startsWith("patch-") }
                    .map { it.name }
                    .sorted()
            for (name in patches) builder.append(name).append(';')
        }
        val meta = File(tinker, "patch_meta.info")
        if (meta.isFile) {
            builder.append("meta=").append(meta.length()).append('@').append(meta.lastModified())
        }
        if (builder.isEmpty()) "0" else hash(builder)
    } catch (_: Throwable) {
        "0"
    }

    /** 指纹哈希。 */
    private fun hash(text: CharSequence): String {
        var stamp = 1125899906842597L
        for (index in text.indices) {
            stamp = stamp * 131 + text[index].code
        }
        return java.lang.Long.toHexString(stamp)
    }
}
