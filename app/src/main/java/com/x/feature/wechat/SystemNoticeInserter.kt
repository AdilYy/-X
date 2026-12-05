package com.x.feature.wechat

import com.x.core.Reflect
import com.x.core.XLog
import java.lang.reflect.Method

private const val TAG = "X/SystemNotice"

/** 微信原生系统提示插入入口。 */
class SystemNoticeInserter(private val method: Method) {

    init {
        method.isAccessible = true
    }

    @Volatile
    private var owner: Any? = null
    private val ownerLock = Any()

    /** 插入一条本机可见的系统提示。 */
    fun insert(talker: String, content: String): Boolean {
        if (talker.isEmpty() || content.isEmpty()) return false
        val target = owner()
        if (target == null) {
            XLog.w(TAG, "系统提示入口实例不可用")
            return false
        }
        return try {
            method.invoke(target, talker, content, "")
            true
        } catch (t: Throwable) {
            XLog.w(TAG, "系统提示插入失败：${XLog.errorType(t)}")
            false
        }
    }

    /** 构造入口声明类的实例。 */
    private fun owner(): Any? {
        val cached = owner
        if (cached != null) return cached
        return synchronized(ownerLock) {
            val current = owner
            if (current != null) {
                current
            } else {
                val created = try {
                    val constructor = method.declaringClass.getDeclaredConstructor()
                    constructor.isAccessible = true
                    constructor.newInstance()
                } catch (_: Throwable) {
                    Reflect.allocate(method.declaringClass)
                }
                owner = created
                created
            }
        }
    }
}

/** 系统提示入口签名校验。 */
object SystemNoticeSignature {

    /** 是否为三字符串参数的 void 方法。 */
    fun matches(method: Method): Boolean {
        val params = method.parameterTypes
        return method.returnType == Void.TYPE &&
                params.size == 3 &&
                params.all { it == String::class.java }
    }
}
