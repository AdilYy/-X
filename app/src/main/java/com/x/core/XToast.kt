package com.x.core

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** 模块操作的单次短提示。 */
object XToast {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var current: Toast? = null

    fun show(context: Context?, text: String, duration: Int = Toast.LENGTH_SHORT) {
        if (context == null) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(context, text, duration) }
            return
        }
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return
        runCatching {
            current?.cancel()
            current = Toast.makeText(context.applicationContext, text, duration).also { it.show() }
        }
    }
}
