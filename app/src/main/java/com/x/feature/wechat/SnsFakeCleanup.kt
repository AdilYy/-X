package com.x.feature.wechat

/** 伪互动清理的确认顺序。 */
internal object SnsFakeCleanup {
    fun clear(source: ByteArray?, merge: (ByteArray) -> ByteArray?,
              write: (ByteArray) -> Boolean, save: () -> Boolean): Boolean {
        if (source == null || source.isEmpty()) return false
        val result = merge(source) ?: return false
        if (!write(result)) return false
        return save()
    }
}
