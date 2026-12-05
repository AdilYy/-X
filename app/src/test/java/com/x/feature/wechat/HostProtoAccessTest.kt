package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test

class HostProtoAccessTest {
    class Proto {
        @JvmField var bytes = byteArrayOf(1)
        fun toByteArray() = bytes
        fun parseFrom(value: ByteArray): Proto { bytes = value; return this }
    }
    open class Metadata { @JvmField var profile = Proto() }
    class Wrapper : Metadata() { @JvmField var payload = Proto() }
    class Response { @JvmField var wrapper = Wrapper(); fun getRespObj() = wrapper }
    class Ambiguous { @JvmField var first = Proto(); @JvmField var second = Proto() }
    class AmbiguousResponse { @JvmField var wrapper = Ambiguous(); fun getRespObj() = wrapper }
    class StaticProto {
        @JvmField var bytes = byteArrayOf(1)
        fun toByteArray() = bytes
        companion object { @JvmStatic fun parseFrom(value: ByteArray) = StaticProto().apply { bytes = value } }
    }
    class StaticWrapper { @JvmField var payload = StaticProto() }
    class StaticResponse { @JvmField var wrapper = StaticWrapper(); fun getRespObj() = wrapper }
    class Carrier { @JvmField var json = """{"ad_slot_data":[1],"business":"keep"}""" }
    class Transfer { @JvmField var payload = Carrier() }

    @Test fun `实例parseFrom在新对象上执行并替换包装字段`() {
        val response = Response()
        val original = response.wrapper.payload
        val metadata = response.wrapper.profile
        assertTrue(HostProtoAccess.editResponse(response) { byteArrayOf(2,3) })
        assertNotSame(original,response.wrapper.payload)
        assertArrayEquals(byteArrayOf(1),original.bytes)
        assertArrayEquals(byteArrayOf(2,3),response.wrapper.payload.bytes)
        assertSame(metadata,response.wrapper.profile)
    }

    @Test fun `静态parseFrom返回值必须写回字段`() {
        val response = StaticResponse()
        val original = response.wrapper.payload
        HostProtoAccess.editResponse(response) { byteArrayOf(4) }
        assertNotSame(original,response.wrapper.payload)
        assertArrayEquals(byteArrayOf(4),response.wrapper.payload.bytes)
    }

    @Test fun `协议字段不唯一不猜测也不触碰响应`() {
        val response = AmbiguousResponse()
        var called = false
        assertThrows(IllegalStateException::class.java) {
            HostProtoAccess.editResponse(response) { called = true; byteArrayOf(2) }
        }
        assertFalse(called)
        assertArrayEquals(byteArrayOf(1),response.wrapper.first.bytes)
    }

    @Test fun `转换异常与无修改结果都保留原对象`() {
        val response = Response()
        val original = response.wrapper.payload
        assertFalse(HostProtoAccess.editResponse(response) { null })
        assertThrows(IllegalStateException::class.java) { HostProtoAccess.editResponse(response) { error("bad") } }
        assertSame(original,response.wrapper.payload)
    }

    @Test fun `传输回调只清理广告槽并保留业务字段`() {
        val response = Transfer()
        HostProtoAccess.cleanTransfer(response)
        assertTrue(response.payload.json.contains("keep"))
        assertTrue(response.payload.json.contains("\"ad_slot_data\":[]"))
        val cleaned = response.payload.json
        HostProtoAccess.cleanTransfer(response)
        assertEquals(cleaned, response.payload.json)
    }
}
