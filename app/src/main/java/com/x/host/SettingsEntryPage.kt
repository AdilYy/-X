package com.x.host

import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 设置入口的页面身份与标题判定。 */
internal object SettingsEntryPage {
    private val titles = setOf("设置", "設定", "Settings")

    fun allows(activityMatches: Boolean, fragmentMatches: Boolean,
               fragmentBased: Boolean, title: String): Boolean {
        if (!activityMatches && !fragmentMatches) return false
        val text = title.trim()
        if (text.isEmpty()) return fragmentMatches || !fragmentBased
        return if (fragmentBased) text in titles else titles.any { text.contains(it) }
    }
}

/** 当前展示设置主页的 Fragment 与所属页面。 */
internal class SettingsEntryScope<A : Any> {
    private val fragments = WeakHashMap<Any, WeakReference<A>>()

    @Synchronized
    fun resume(fragment: Any, activity: A) {
        fragments[fragment] = WeakReference(activity)
    }

    @Synchronized
    fun pause(fragment: Any): A? = fragments.remove(fragment)?.get()

    @Synchronized
    fun contains(activity: A): Boolean = fragments.values.any { it.get() === activity }

    @Synchronized
    fun clear() = fragments.clear()
}
