package com.x.host

import org.junit.Assert.*
import org.junit.Test

class EarlyPadScopeTest {
    @Test fun `宿主变化不能复用早期描述符`() {
        assertNotEquals(EarlyPadScope.build("host-one", "rule", "patch", "loaded"),
                EarlyPadScope.build("host-two", "rule", "patch", "loaded"))
    }
    @Test fun `规则变化不能复用早期描述符`() {
        assertNotEquals(EarlyPadScope.build("host", "rule-one", "patch", "loaded"),
                EarlyPadScope.build("host", "rule-two", "patch", "loaded"))
    }
    @Test fun `补丁和加载DEX各自参与环境校验`() {
        val base = EarlyPadScope.build("host", "rule", "patch", "loaded")
        assertNotEquals(base, EarlyPadScope.build("host", "rule", "new-patch", "loaded"))
        assertNotEquals(base, EarlyPadScope.build("host", "rule", "patch", "new-loaded"))
    }
    @Test fun `输入不完整不生成可用指纹`() {
        assertNull(EarlyPadScope.of(null, null, null, javaClass.classLoader!!))
    }
}
