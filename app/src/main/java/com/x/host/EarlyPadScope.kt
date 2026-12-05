package com.x.host

import com.x.dex.DexCacheScope
import com.x.dex.LoadedDexInputs
import com.x.dex.PatchFingerprint
import java.io.File
import java.util.zip.ZipFile

/** 早期平板方法缓存的宿主、规则和加载环境。 */
internal object EarlyPadScope {
    const val KEY = "tablet_pad_scope"

    fun of(apkPath: String?, dataDir: String?, moduleApk: String?, loader: ClassLoader): String? = try {
        if (apkPath.isNullOrBlank() || dataDir.isNullOrBlank() || moduleApk.isNullOrBlank()) null else {
            val apk = File(apkPath)
            val inputs = LoadedDexInputs.capture(loader)
            if (!apk.isFile || inputs.paths.isEmpty() || inputs.memoryBacked ||
                    inputs.paths.none { File(it).canonicalPath == apk.canonicalPath }) null else {
                val rule = ZipFile(moduleApk).use { zip ->
                    val entry = checkNotNull(zip.getEntry("assets/anchors/wechat.json"))
                    check(entry.crc >= 0L)
                    "${entry.crc}:${entry.size}"
                }
                build("${apk.canonicalPath}|${apk.length()}|${apk.lastModified()}", rule,
                        PatchFingerprint.of(File(dataDir, "tinker")), inputs.fingerprint())
            }
        }
    } catch (_: Exception) {
        null
    }

    internal fun build(host: String, rule: String, patch: String, loadedDex: String): String =
            DexCacheScope.build(host, "early-1:$rule", patch, loadedDex)
}
