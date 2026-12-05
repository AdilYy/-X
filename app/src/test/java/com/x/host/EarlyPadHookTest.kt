package com.x.host

import com.x.core.MethodDescriptor
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class EarlyPadHookTest {
    class Target { fun tablet(value: Int) = false }

    @Test fun `同一实际方法只安装一次并可供正常通道识别`() {
        val method = Target::class.java.getDeclaredMethod("tablet", Int::class.javaPrimitiveType)
        var count = 0
        val framework = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface::class.java)) {
            _, call, _ ->
            check(call.name == "hook")
            object : XposedInterface.HookBuilder {
                override fun setId(value: String?): XposedInterface.HookBuilder = this
                override fun setPriority(value: Int): XposedInterface.HookBuilder = this
                override fun setExceptionMode(value: XposedInterface.ExceptionMode): XposedInterface.HookBuilder = this
                override fun intercept(hooker: XposedInterface.Hooker): XposedInterface.HookHandle {
                    count++
                    return object : XposedInterface.HookHandle {
                        override fun getExecutable() = method
                        override fun getId() = "test"
                        override fun unhook() {}
                        override fun replaceHook(hooker: XposedInterface.Hooker) = this
                    }
                }
            }
        } as XposedInterface
        val hooks = HookManager(framework, "test")
        val install = EarlyPadCheck::class.java.getDeclaredMethod("hookDescriptor", HookManager::class.java,
                ClassLoader::class.java, String::class.java).apply { isAccessible = true }
        val descriptor = MethodDescriptor.of(method)
        assertEquals(true, install.invoke(EarlyPadCheck, hooks, javaClass.classLoader, descriptor))
        assertEquals(true, install.invoke(EarlyPadCheck, hooks, javaClass.classLoader, descriptor))
        assertTrue(EarlyPadCheck.owns(method))
        assertEquals(1, count)
    }
}
