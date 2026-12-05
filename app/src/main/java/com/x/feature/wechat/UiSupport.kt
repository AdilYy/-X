package com.x.feature.wechat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.widget.Toast

/** 宿主界面工具。 */
object UiSupport {

    /** 从视图取宿主 Activity。 */
    fun activityOf(view: View?): Activity? {
        var current: Context? = view?.context
        repeat(24) {
            if (current is Activity) return current
            val next = (current as? ContextWrapper)?.baseContext ?: return null
            if (next === current) return null
            current = next
        }
        return null
    }

    /** 复制文本到剪贴板。 */
    fun copy(context: Context?, label: String, text: String): Boolean {
        if (context == null) return false
        return try {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    ?: return false
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** 取异常链最内层的原因文案，没有 message 时用类名。 */
    fun rootMessage(t: Throwable): String {
        var current = t
        while (current.cause != null && current.cause !== current) {
            current = current.cause!!
        }
        val message = current.message
        return if (message.isNullOrBlank()) current.javaClass.simpleName else message
    }

    /** 显示提示，[duration] 默认短。 */
    fun toast(context: Context?, text: String, duration: Int = Toast.LENGTH_SHORT) {
        com.x.core.XToast.show(context, text, duration)
    }

}
