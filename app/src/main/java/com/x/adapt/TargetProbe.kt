package com.x.adapt

import java.lang.reflect.AccessibleObject
import java.lang.reflect.Member
import java.lang.reflect.Modifier

/** 交付前探针：确认反射成员真的能读、能调。 */
object TargetProbe {

    /**
     * 探一次成员可用性，顺带打开访问检查。
     *
     * @return null 表示可用，否则是不可用的原因
     */
    fun reject(member: Any?): String? {
        if (member == null) return "成员为空"
        if (member !is AccessibleObject) return null
        return try {
            member.isAccessible = true
            null
        } catch (t: Throwable) {
            if (isNaturallyAccessible(member)) {
                null
            } else {
                "无法开启访问: ${t.javaClass.simpleName}"
            }
        }
    }

    private fun isNaturallyAccessible(member: Any): Boolean {
        if (member !is Member) return false
        return Modifier.isPublic(member.modifiers) &&
                Modifier.isPublic(member.declaringClass.modifiers)
    }
}
