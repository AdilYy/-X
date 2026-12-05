package com.x.config

import android.content.SharedPreferences
import com.x.core.XLog
import io.github.libxposed.api.XposedInterface

private const val TAG = "X/Config"

/** SharedPreferences 配置来源。 */
open class SharedPrefsConfigSource(
        private val prefs: SharedPreferences?,
        override val origin: String
) : ConfigSource {

    override fun getBoolean(key: String, default: Boolean): Boolean = try {
        prefs?.getBoolean(key, default) ?: default
    } catch (t: Throwable) {
        XLog.w(TAG, "读取 $key 失败：${t.message}")
        default
    }

    override fun getString(key: String, default: String): String = try {
        prefs?.getString(key, default) ?: default
    } catch (t: Throwable) {
        XLog.w(TAG, "读取 $key 失败：${t.message}")
        default
    }
}

/** 远端配置来源。 */
class RemotePrefsConfigSource(
        framework: XposedInterface,
        name: String = XConfig.PREFS_NAME
) : ConfigSource {

    private val delegate: SharedPrefsConfigSource

    override val origin: String

    init {
        val remote = try {
            framework.getRemotePreferences(name)
        } catch (t: Throwable) {
            XLog.w(TAG, "getRemotePreferences 不可用，使用默认值：${t.message}")
            null
        }
        origin = if (remote != null) "remote-preferences" else "defaults"
        delegate = SharedPrefsConfigSource(remote, origin)
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
            delegate.getBoolean(key, default)

    override fun getString(key: String, default: String): String =
            delegate.getString(key, default)
}
