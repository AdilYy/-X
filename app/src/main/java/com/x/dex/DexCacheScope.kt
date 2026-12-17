package com.x.dex

/** 缓存指纹。 */
object DexCacheScope {

    /** DexKit 查询语义与描述符缓存的兼容版本。 */
    private const val RESOLVER_VERSION = 6

    /** 宿主、规则、补丁与解析器对应的缓存分区。 */
    fun build(
            baseFingerprint: String,
            rulesToken: String,
            patch: String,
            loadedDex: String = "",
            resolverVersion: Int = RESOLVER_VERSION
    ): String {
        val base = "dexkit$resolverVersion|$baseFingerprint|$rulesToken|p$patch"
        return if (loadedDex.isEmpty()) base else "$base|d$loadedDex"
    }

    /** 更新实际加载 dex 对应的缓存分区。 */
    internal fun withLoadedDex(scope: String, fingerprint: String): String =
            scope.substringBeforeLast("|d", scope) + "|d" + fingerprint

    /** 描述符缓存所在的宿主配置分区名。 */
    fun prefsName(hostId: String): String = "x_dex_$hostId"

}
