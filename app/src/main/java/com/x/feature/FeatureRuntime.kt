package com.x.feature

import com.x.core.XLog

private const val TAG = "X/FeatureRuntime"

/** 已安装功能实例登记表，供设置页派发开关与外观改动。 */
object FeatureRuntime {

    private val installed = LinkedHashMap<String, Feature>()

    /** 登记已安装的功能。 */
    @Synchronized
    fun register(feature: Feature) {
        installed[feature.spec.id] = feature
    }

    @Synchronized
    fun unregister(id: String) { installed.remove(id) }

    /** 清空登记，重新初始化前调用。 */
    @Synchronized
    fun clear() {
        com.x.feature.wechat.HostWriteRuntime.clear()
        installed.clear()
    }

    /** 按编号取功能。 */
    @Synchronized
    fun find(id: String): Feature? = installed[id]

    /** 开关切换派发。 */
    fun onFeatureToggled(featureId: String, enabled: Boolean) {
        val feature = find(featureId) ?: return
        try {
            feature.onConfigChanged(featureId, enabled)
        } catch (t: Throwable) {
            XLog.w(TAG, "开关回调失败 $featureId: ${t.message}")
        }
    }

    /** 外观配置改动派发。 */
    fun onAppearanceChanged(featureId: String) {
        val feature = find(featureId) ?: return
        try {
            feature.onAppearanceChanged(featureId)
        } catch (t: Throwable) {
            XLog.w(TAG, "外观回调失败 $featureId: ${t.message}")
        }
    }
}
