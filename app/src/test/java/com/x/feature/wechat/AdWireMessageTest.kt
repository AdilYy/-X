package com.x.feature.wechat

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class AdWireMessageTest {
    private fun number(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var current = value
        while (current >= 128) { out.write((current.toInt() and 127) or 128); current = current ushr 7 }
        out.write(current.toInt())
        return out.toByteArray()
    }
    private fun field(id: Int, body: ByteArray) = number((id.toLong() shl 3) or 2) + number(body.size.toLong()) + body
    private fun text(id: Int, value: String) = field(id, value.toByteArray())

    @Test fun `正文只清理已确认的2到3路径`() {
        val json = """{"ad_slot_data":[1],"content":"保留"}"""
        val ordinary = text(8, json)
        val original = ordinary + field(2, text(3, json))
        val result = AdWireMessage.clean(original, true)
        assertEquals(1, result.changed)
        assertArrayEquals(ordinary, result.bytes.copyOfRange(0, ordinary.size))
        assertTrue(result.bytes.toString(Charsets.UTF_8).contains("保留"))
    }

    @Test fun `未修改字段和非规范整数编码逐字节保留`() {
        val unknown = byteArrayOf(8, 0x81.toByte(), 0)
        val original = unknown + text(12, """{"advertisement_num":2}""")
        val result = AdWireMessage.clean(original, false)
        assertArrayEquals(unknown, result.bytes.copyOfRange(0, unknown.size))
        assertEquals(1, result.changed)
    }

    @Test fun `相同接口里的普通字段6文章不删除`() {
        val original = field(4, text(1,"title") + field(6, text(2,"article body")))
        val result = AdWireMessage.clean(original, false)
        assertSame(original, result.bytes)
        assertEquals(0, result.changed)
    }

    @Test fun `只移除带创意名和广告载荷的91条目`() {
        val normal = field(4, text(1,"normal") + field(6, text(1,"body")))
        val creative = text(1,"ad_card123_456") + text(2,"""{"weixinadinfo":{"ad_posid":2}}""")
        val ad = field(4, text(1,"ad") + field(91, creative))
        val result = AdWireMessage.clean(normal + ad, false)
        assertEquals(1, result.changed)
        assertArrayEquals(normal, result.bytes)
    }

    @Test fun `只有类似创意名而没有广告载荷时保留`() {
        val ordinary = field(4, field(91, text(1,"ad_card123") + text(2,"ordinary")))
        assertArrayEquals(ordinary, AdWireMessage.clean(ordinary, false).bytes)
    }

    @Test fun `无法解析的嵌套二进制和非法UTF8不改写`() {
        val original = field(4, byteArrayOf(0x7b, 0xff.toByte(), 0x7d))
        assertSame(original, AdWireMessage.clean(original, false).bytes)
    }

    @Test fun `截断与越界消息明确拒绝且不改变原始数组`() {
        val bytes = byteArrayOf(10, 100, 1)
        assertThrows(IllegalArgumentException::class.java) { AdWireMessage.clean(bytes, false) }
        assertArrayEquals(byteArrayOf(10,100,1), bytes)
        assertThrows(IllegalArgumentException::class.java) { AdWireMessage.clean(ByteArray(AdWireMessage.MAX_BYTES + 1), false) }
    }

    @Test fun `过深嵌套消息保持原样`() {
        var bytes = text(12,"""{"advertisement_num":2}""")
        repeat(20) { bytes = field(4, bytes) }
        assertSame(bytes, AdWireMessage.clean(bytes, false).bytes)
    }

    @Test fun `嵌套修改只重建广告字段并完整保留前后数据`() {
        val before = byteArrayOf(8, 0x81.toByte(), 0) + text(9, "before".repeat(40))
        val after = text(10, "after".repeat(40))
        val ad = text(3, """{"advertisement_num":2,"content":"保留"}""")
        val cleaned = text(3, """{"advertisement_num":0,"content":"保留"}""")
        val original = before + field(2, before + ad + after) + after
        val result = AdWireMessage.clean(original, true)
        assertArrayEquals(before + field(2, before + cleaned + after) + after, result.bytes)
        assertEquals(1, result.changed)
    }

    @Test fun `一次移除多个广告仍保留夹在中间和尾部的普通数据`() {
        val creative = text(1, "ad_card123_456") + text(2, """{"weixinadinfo":{}}""")
        val ad = field(4, field(91, creative))
        val normal = field(4, text(1, "normal") + text(6, "ordinary article"))
        val tail = byteArrayOf(8, 0x81.toByte(), 0)
        val result = AdWireMessage.clean(ad + normal + ad + tail, false)
        assertArrayEquals(normal + tail, result.bytes)
        assertEquals(2, result.changed)
    }

    @Test fun `未命中正文路径的大字段保持原数组且不尝试清理`() {
        val ordinary = text(8, """{"advertisement_num":2,"content":"${"x".repeat(256_000)}"}""")
        val result = AdWireMessage.clean(ordinary, true)
        assertSame(ordinary, result.bytes)
        assertEquals(0, result.matched)
    }

    @Test fun `嵌套长度边界不能读取下一个字段的内容`() {
        val malformed = field(4, byteArrayOf(10, 10, 1))
        val suffix = text(12, """{"advertisement_num":2}""")
        val result = AdWireMessage.clean(malformed + suffix, false)
        assertArrayEquals(malformed + text(12, """{"advertisement_num":0}"""), result.bytes)
        assertEquals(1, result.changed)
    }
}
