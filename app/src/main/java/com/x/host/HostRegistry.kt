package com.x.host

/** 宿主注册表。 */
object HostRegistry {

    private val profiles: List<HostProfile> = listOf(
            HostProfile(
                    id = "wechat",
                    label = "微信",
                    packageName = "com.tencent.mm",
                    auxProcessSuffixes = listOf(":appbrand"),
                    require64Bit = true,
                    usesDexEngine = true,
                    entry = HostEntry.SETTINGS_ENTRY,
                    earlyHooks = true,
                    mainActivity = "com.tencent.mm.ui.LauncherUI"
            ),
            HostProfile(
                    id = "qq",
                    label = "QQ",
                    packageName = "com.tencent.mobileqq",
                    aliases = listOf("com.tencent.tim"),
                    require64Bit = true,
                    usesDexEngine = true,
                    entry = HostEntry.SETTINGS_ENTRY,
                    earlyHooks = false,
                    mainActivity = "com.tencent.mobileqq.activity.SplashActivity"
            )
    )

    fun find(packageName: String?): HostProfile? =
            profiles.firstOrNull { it.matchesPackage(packageName) }

    fun byId(hostId: String?): HostProfile? = profiles.firstOrNull { it.id == hostId }

    fun all(): List<HostProfile> = profiles
}
