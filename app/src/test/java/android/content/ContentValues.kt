package android.content

/** JVM测试中的键值写入容器。 */
class ContentValues {
    private val values = LinkedHashMap<String?, Any?>()
    fun put(key: String?, value: String?) { values[key] = value }
    fun put(key: String?, value: Int?) { values[key] = value }
    fun put(key: String?, value: Long?) { values[key] = value }
    fun put(key: String?, value: Float?) { values[key] = value }
    fun put(key: String?, value: Double?) { values[key] = value }
    fun put(key: String?, value: Boolean?) { values[key] = value }
    fun getAsString(key: String?): String? = values[key]?.toString()
    fun getAsInteger(key: String?): Int? = (values[key] as? Number)?.toInt()
    fun getAsLong(key: String?): Long? = (values[key] as? Number)?.toLong()
    fun get(key: String?): Any? = values[key]
    fun size(): Int = values.size
}
