package com.x.host

import android.content.Context
import android.os.Build
import java.io.File

/** 宿主版本信息。 */
data class HostVersion(
        val versionCode: Long,
        val versionName: String,
        val apkPath: String,
        /** 宿主名称，设置页与诊断文案按它显示。 */
        val hostLabel: String = "宿主"
) {
    /** 版本号是否可读。 */
    val isKnown: Boolean
        get() = versionCode > 0 && VERSION_PATTERN.containsMatchIn(versionName)

    /** 版本名称。 */
    fun name(): String = versionName

    /** 显示名称。 */
    fun displayName(): String = "$versionName($versionCode)"

    /** 补丁指纹。 */
    fun baseFingerprint(): String {
        val apk = File(apkPath)
        return "$versionCode|${apk.length()}|${apk.lastModified()}"
    }

    companion object {
        private val VERSION_PATTERN = Regex("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?")

        /** 读取宿主版本。 */
        fun read(context: Context, packageName: String): HostVersion {
            val info = context.packageManager.getPackageInfo(packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            return HostVersion(
                    code,
                    info.versionName ?: "?",
                    info.applicationInfo?.sourceDir ?: "",
                    HostRegistry.find(packageName)?.label ?: "宿主"
            )
        }
    }
}
