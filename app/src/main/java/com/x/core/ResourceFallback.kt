package com.x.core

import android.content.res.Resources
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface

/**
 * 宿主进程里取不到字符串资源时兜底成空串。
 *
 * Compose 的光标手柄、选择手柄走弹层渲染，会读库自带的字符串资源；宿主资源表里没有这些 id，
 * 抛出的 NotFoundException 发生在 Compose 的组合协程里，宿主接不住，整个进程会被带走。
 */
object ResourceFallback {

    private const val ID = "resource_fallback"

    fun install(hooks: HookManager) {
        val method = try {
            Resources::class.java.getDeclaredMethod("getString", Int::class.javaPrimitiveType)
        } catch (throwable: Throwable) {
            XLog.w(ID, "字符串兜底不可用：${throwable.javaClass.simpleName}")
            return
        }
        hooks.hook(
                method,
                XposedInterface.Hooker { chain ->
                    try {
                        chain.proceed()
                    } catch (throwable: Throwable) {
                        if (throwable is Resources.NotFoundException) "" else throw throwable
                    }
                },
                ID
        )
    }
}
