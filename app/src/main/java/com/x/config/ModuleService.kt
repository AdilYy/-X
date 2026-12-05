package com.x.config

import com.x.core.XLog
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

private const val TAG = "X/Config"

/** 框架服务连接与远端配置获取。 */
object ModuleService : XposedServiceHelper.OnServiceListener {

    @Volatile
    private var service: XposedService? = null

    @Volatile
    var bound: Boolean = false
        private set

    fun init() {
        try {
            XposedServiceHelper.registerListener(this)
        } catch (t: Throwable) {
            XLog.e(TAG, "注册框架服务监听失败", t)
        }
    }

    override fun onServiceBind(bound: XposedService) {
        service = bound
        this.bound = true
        XLog.i(TAG, "框架服务已连接：${bound.frameworkName} 接口版本 ${bound.apiVersion}")
    }

    override fun onServiceDied(dead: XposedService) {
        service = null
        bound = false
        XLog.w(TAG, "框架服务断开")
    }
}
