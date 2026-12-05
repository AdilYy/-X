package com.x.core

import org.junit.Assert.*
import org.junit.Test

class MethodDescriptorTest {
    class Target { fun check(values: IntArray): Array<String> = values.map(Int::toString).toTypedArray() }
    private val method = Target::class.java.getDeclaredMethod("check", IntArray::class.java)
    private val descriptor = MethodDescriptor.of(method)
    private val loader = javaClass.classLoader!!

    @Test fun `完整参数数组与返回数组往返保持一致`() {
        assertEquals(method, MethodDescriptor.resolve(descriptor, loader))
    }

    @Test fun `类名方法参数相同但返回类型不同必须拒绝`() {
        assertNull(MethodDescriptor.resolve(descriptor.substringBeforeLast(')') + ")Z", loader))
    }

    @Test fun `缺失或多余返回类型不能还原`() {
        assertNull(MethodDescriptor.resolve(descriptor.substringBeforeLast(')') + ")", loader))
        assertNull(MethodDescriptor.resolve(descriptor + "garbage", loader))
    }
}
