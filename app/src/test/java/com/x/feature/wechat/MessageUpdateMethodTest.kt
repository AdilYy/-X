package com.x.feature.wechat

import com.x.feature.FeatureContext
import com.x.hook.HookManager
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class MessageUpdateMethodTest {
    class Entity
    class Contract { fun identity(talker: String, id: Long) = Entity() }
    class Exact {
        fun correct(id: Long, message: Entity) = 1
        fun be(id: Long, wrong: String) = 1
        fun broad(id: Long, wrong: Any) = 1
    }
    class Ambiguous {
        fun be(id: Long, message: Entity) = 1
        fun another(id: Long, message: Entity) = 1
    }
    open class Parent { open fun update(id: Long, message: Entity) = 1 }
    class Child : Parent() { override fun update(id: Long, message: Entity) = 2 }
    class Wrong { fun update(id: Long, message: String) = 1 }

    private fun api(): HostWriteApi {
        val framework = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface::class.java)) {
            _, _, _ -> error("No hooks expected")
        } as XposedInterface
        val identity = Contract::class.java.getDeclaredMethod("identity", String::class.java, Long::class.javaPrimitiveType)
        return HostWriteApi(FeatureContext(HookManager(framework, "test"), FakeConfig(),
                mapOf("message_identity" to listOf(identity)), javaClass.classLoader!!))
    }

    @Test fun `只接受完整消息参数类型而不偏好be`() {
        assertEquals("correct", api().findUpdateMessage(Exact())?.name)
    }

    @Test fun `多个完整形状不猜首项`() {
        assertNull(api().findUpdateMessage(Ambiguous()))
    }

    @Test fun `子类覆写和父类同签名只算一个入口`() {
        val method = api().findUpdateMessage(Child())
        assertEquals(Child::class.java, method?.declaringClass)
    }

    @Test fun `只有错误消息参数时返回缺失`() {
        assertNull(api().findUpdateMessage(Wrong()))
    }
}
