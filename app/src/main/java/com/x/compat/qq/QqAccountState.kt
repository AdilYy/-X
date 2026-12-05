package com.x.compat.qq

/** 当前 QQ 账号与运行时的生命周期。 */
internal class QqAccountState(private val changed: () -> Unit) {
    class Session(val app: Any, val uid: String)
    private var session: Session? = null

    @Synchronized
    fun update(app: Any?, uid: String): Session? {
        val known = session
        if (app == null || uid.isBlank()) {
            if (known != null) {
                session = null
                changed()
            }
            return null
        }
        if (known?.app === app && known.uid == uid) return known
        session = null
        changed()
        return Session(app, uid).also { session = it }
    }
}
