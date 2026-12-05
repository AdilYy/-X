package com.x.dex

import java.io.File
import java.lang.reflect.Field
import java.security.MessageDigest

/** 宿主类加载器当前的 dex 输入与缓存指纹。 */
internal class LoadedDexInputs private constructor(
        val loader: ClassLoader,
        val paths: List<String>,
        val memoryBacked: Boolean,
        private val inspected: Boolean,
        private val memoryTokens: List<String> = emptyList()
) {
    private val token = computeFingerprint()

    fun fingerprint(): String = token

    private fun computeFingerprint(): String {
        val text = buildString {
            append(loader.javaClass.name).append('|').append(inspected)
            for (path in paths) {
                val file = File(path)
                append('\n').append(path).append('|').append(file.length()).append('|').append(file.lastModified())
            }
            if (memoryBacked) {
                append("|memory:").append(System.identityHashCode(loader))
                memoryTokens.forEach { append('|').append(it) }
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun capture(loader: ClassLoader): LoadedDexInputs {
            var current: ClassLoader? = loader
            while (current != null) {
                val owner = current
                val pathList = field(owner.javaClass, "pathList")?.let { read(it, owner) }
                val elements = pathList?.let { list ->
                    field(list.javaClass, "dexElements")?.let { read(it, list) } as? Array<*>
                }
                if (elements != null) {
                    val paths = LinkedHashSet<String>()
                    val memoryTokens = ArrayList<String>()
                    var memory = false
                    for (element in elements.filterNotNull()) {
                        val dex = field(element.javaClass, "dexFile")?.let { read(it, element) }
                        val path = dex?.let(::dexPath) ?: elementPath(element)
                        if (!path.isNullOrBlank()) paths.add(path)
                        if (dex != null && (path.isNullOrBlank() || !File(path).isFile)) {
                            memory = true
                            val cookie = field(dex.javaClass, "mCookie")?.let { read(it, dex) }
                            memoryTokens.add(System.identityHashCode(dex).toString() + ":" + when (cookie) {
                                is LongArray -> cookie.joinToString(",")
                                else -> System.identityHashCode(cookie).toString()
                            })
                        }
                    }
                    return LoadedDexInputs(owner, paths.toList(), memory, true, memoryTokens)
                }
                current = owner.parent
            }
            return LoadedDexInputs(loader, emptyList(), false, false)
        }

        private fun dexPath(dex: Any): String? =
                (field(dex.javaClass, "mFileName")?.let { read(it, dex) } as? String)
                        ?.takeIf { it.isNotBlank() }
                        ?: runCatching { dex.javaClass.getMethod("getName").invoke(dex) as? String }.getOrNull()

        private fun elementPath(element: Any): String? {
            for (name in listOf("path", "file", "zip")) {
                val value = field(element.javaClass, name)?.let { read(it, element) }
                val path = when (value) {
                    is File -> value.path
                    is String -> value
                    else -> null
                }
                if (!path.isNullOrBlank()) return path
            }
            return null
        }

        private fun read(field: Field, owner: Any): Any? = runCatching { field.get(owner) }.getOrNull()

        private fun field(type: Class<*>, name: String): Field? {
            var current: Class<*>? = type
            while (current != null) {
                val owner = current
                try {
                    return owner.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: ReflectiveOperationException) {
                    current = owner.superclass
                } catch (_: RuntimeException) {
                    return null
                }
            }
            return null
        }
    }
}
