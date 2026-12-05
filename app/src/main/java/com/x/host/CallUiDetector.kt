package com.x.host

/** 通话界面判定：通话页走平板布局会被拆成分栏。 */
object CallUiDetector {

    private const val CALL_UI_PREFIX = "com.tencent.mm.pluginsdk.ui.chat"

    /** 当前调用栈是否来自语音或视频通话界面。 */
    fun inCallUi(): Boolean {
        for (element in Throwable().stackTrace) {
            val className = element.className ?: continue
            if (className.startsWith(CALL_UI_PREFIX)) return true
        }
        return false
    }
}
