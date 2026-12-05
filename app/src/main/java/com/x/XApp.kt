package com.x

import android.app.Application
import com.x.config.ModuleService

/** 模块应用。 */
class XApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ModuleService.init()
    }
}
