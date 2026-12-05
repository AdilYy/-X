package com.x.feature.wechat

import com.x.feature.FeatureContext
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class HostWriteApiSessionTest {
    class Message(val account: String)
    class Storage(private val account: String) {
        fun identity(talker: String, id: Long) = Message(account)
    }
    private fun api(resolve: () -> Any?): HostWriteApi {
        val framework = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface::class.java)) {
            _, _, _ -> error("No hooks expected")
        } as XposedInterface
        val identity = Storage::class.java.getDeclaredMethod("identity", String::class.java, Long::class.javaPrimitiveType)
        return HostWriteApi(FeatureContext(HookManager(framework, "test"), FakeConfig(),
                mapOf("message_identity" to listOf(identity)), javaClass.classLoader!!), resolve)
    }

    @Test fun `首次服务为空之后仍可取得实例`() {
        var current: Storage? = null
        val api = api { current }
        assertNull(api.byIdentity("peer", 1))
        current = Storage("one")
        assertEquals("one", (api.byIdentity("peer", 1) as? Message)?.account)
    }

    @Test fun `相同类型的服务实例替换后使用新实例`() {
        var current = Storage("one")
        val api = api { current }
        assertEquals("one", (api.byIdentity("peer", 1) as? Message)?.account)
        current = Storage("two")
        assertEquals("two", (api.byIdentity("peer", 1) as? Message)?.account)
    }

    @Test fun `服务消失和解析异常均不回用旧实例`() {
        var current: Storage? = Storage("one")
        var broken = false
        val api = api { check(!broken); current }
        assertNotNull(api.byIdentity("peer", 1))
        current = null
        assertNull(api.byIdentity("peer", 1))
        current = Storage("two")
        broken = true
        assertNull(api.byIdentity("peer", 1))
        broken = false
        assertEquals("two", (api.byIdentity("peer", 1) as? Message)?.account)
    }
}
