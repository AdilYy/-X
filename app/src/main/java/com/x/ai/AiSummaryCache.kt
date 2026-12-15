package com.x.ai

import java.security.MessageDigest

/** 当前宿主进程内的有界摘要片段缓存。 */
internal class AiSummaryCache(
        private val maxEntries: Int = 96,
        private val maxCharacters: Int = 512_000
) {
    private val values = object : LinkedHashMap<String, String>(16, 0.75f, true) {}
    private var characters = 0

    init {
        require(maxEntries > 0 && maxCharacters > 0)
    }

    @Synchronized
    fun get(key: String): String? = values[key]

    @Synchronized
    fun put(key: String, value: String) {
        if (value.isBlank() || value.length > maxCharacters) return
        values.remove(key)?.let { characters -= it.length }
        values[key] = value
        characters += value.length
        val iterator = values.entries.iterator()
        while ((values.size > maxEntries || characters > maxCharacters) && iterator.hasNext()) {
            characters -= iterator.next().value.length
            iterator.remove()
        }
    }

    @Synchronized
    fun clear() {
        values.clear()
        characters = 0
    }

    companion object {
        private const val HEX = "0123456789abcdef"

        fun key(namespace: String, instruction: String, input: String, outputTokens: Int): String {
            val digest = MessageDigest.getInstance("SHA-256")
            listOf(namespace, instruction, outputTokens.toString(), input).forEach { part ->
                val bytes = part.toByteArray(Charsets.UTF_8)
                digest.update((bytes.size ushr 24).toByte())
                digest.update((bytes.size ushr 16).toByte())
                digest.update((bytes.size ushr 8).toByte())
                digest.update(bytes.size.toByte())
                digest.update(bytes)
            }
            val bytes = digest.digest()
            val chars = CharArray(bytes.size * 2)
            bytes.forEachIndexed { index, byte ->
                val value = byte.toInt() and 0xFF
                chars[index * 2] = HEX[value ushr 4]
                chars[index * 2 + 1] = HEX[value and 0x0F]
            }
            return String(chars)
        }
    }
}
