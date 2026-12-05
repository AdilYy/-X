package com.x.compat.qq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class QqProtoRecallTest {
    @Test
    fun ordinaryGroupMessageIsNeverSwallowed() {
        val content = number(1, 82) + number(5, 825533) +
                number(6, 1795000000) + number(32, 900000000000000000L)
        val packet = nested(1, nested(1, nested(2, "u_member".toByteArray())) +
                nested(2, content) + nested(3, nested(1, "hello".toByteArray())))
        val result = QqProto.msgPush(packet, "u_me")
        assertNull(result.recalls)
        assertSame(packet, result.bytes)
    }

    @Test
    fun verifiedGroupRecallKeepsGroupAndSenderCoordinates() {
        val target = number(1, 825533) + number(2, 1795000000) +
                nested(6, "u_member".toByteArray())
        val operation = ByteArray(7) + number(4, 559739448) +
                nested(11, nested(1, "u_member".toByteArray()) + nested(3, target))
        val packet = nested(1, nested(1, nested(2, "u_member".toByteArray())) +
                nested(2, number(1, 732)) + nested(3, nested(2, operation)))
        val result = QqProto.msgPush(packet, "u_me")
        val recall = result.recalls!!.single()
        assertSame(packet, result.bytes)
        assertTrue(recall.group)
        assertEquals("559739448", recall.peerId)
        assertEquals("u_member", recall.senderUid)
        assertEquals(825533L, recall.msgSeq)
    }

    @Test
    fun truncatedPacketRemainsUntouched() {
        val packet = byteArrayOf(10, 127, 1)
        val result = QqProto.msgPush(packet, "u_me")
        assertNull(result.recalls)
        assertSame(packet, result.bytes)
    }

    private fun number(field: Int, value: Long): ByteArray = varint(field.toLong() shl 3) + varint(value)

    private fun nested(field: Int, value: ByteArray): ByteArray =
            varint((field.toLong() shl 3) or 2) + varint(value.size.toLong()) + value

    private fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var remaining = value
        while (remaining and -128L != 0L) {
            out.write(((remaining and 127) or 128).toInt())
            remaining = remaining ushr 7
        }
        out.write(remaining.toInt())
        return out.toByteArray()
    }
}
