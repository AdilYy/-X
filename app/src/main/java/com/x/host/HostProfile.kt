package com.x.host

import com.x.feature.FeatureProcess

/** 模块入口挂在哪。 */
enum class HostEntry {

    /** 宿主设置页加一项。 */
    SETTINGS_ENTRY,

    /** 暂不提供入口。 */
    NONE
}

/** 宿主契约。 */
data class HostProfile(
        val id: String,
        val label: String,
        val packageName: String,
        val aliases: List<String> = emptyList(),
        val auxProcessSuffixes: List<String> = emptyList(),
        /** 容器类进程后缀，例如小程序运行环境。 */
        val webProcessSuffixes: List<String> = listOf(":appbrand"),
        val require64Bit: Boolean = true,
        /** 是否需要运行时 DEX 解析。 */
        val usesDexEngine: Boolean = true,
        /** 模块入口位置。 */
        val entry: HostEntry = HostEntry.SETTINGS_ENTRY,
        /** 是否安装宿主早期专用钩子。 */
        val earlyHooks: Boolean = false,
        /** 主界面 Activity 类名，闪屏未离场时只认这个页面承接弹窗。 */
        val mainActivity: String = ""
) {
    fun matchesPackage(pkg: String?): Boolean =
            pkg != null && (pkg == packageName || aliases.contains(pkg))

    fun acceptsProcess(pkg: String?, process: String?): Boolean {
        if (!matchesPackage(pkg) || process == null) return false
        if (process == pkg) return true
        val colon = process.indexOf(':')
        if (colon < 0) return false
        val suffix = process.substring(colon)
        return auxProcessSuffixes.any { suffix == it || suffix.startsWith(it) }
    }

    /** 进程名对应的进程类别，用于按进程筛功能。 */
    fun processKinds(process: String?): Set<FeatureProcess> {
        if (process.isNullOrEmpty() || process == packageName) {
            return setOf(FeatureProcess.MAIN)
        }
        val suffix = process.substring(process.indexOf(':'))
        return if (webProcessSuffixes.any { suffix.startsWith(it) }) {
            setOf(FeatureProcess.WEB)
        } else {
            setOf(FeatureProcess.AUX)
        }
    }

    fun namespace(): String = "x_$id"
}
