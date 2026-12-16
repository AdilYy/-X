package com.x.feature.wechat

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** 按消息边界读取 protobuf 字段，保留原始编码位置。 */
internal class ProtoReader(private val bytes: ByteArray) {

    internal data class Field(
            val number: Int,
            val wire: Int,
            val start: Int,
            val keyEnd: Int,
            val payloadStart: Int,
            val end: Int
    )

    private var parsedFields = 0

    fun fields(): List<Field> = fields(0, bytes.size)

    fun fields(parent: Field): List<Field> {
        require(parent.wire == 2) { "预期 protobuf 消息字段" }
        return fields(parent.payloadStart, parent.end)
    }

    fun number(field: Field): Long {
        require(field.wire == 0)
        var n = 0L
        for (i in field.end - 1 downTo field.payloadStart) n = (n shl 7) or (bytes[i].toLong() and 127L)
        return n
    }

    fun string(field: Field): String {
        require(field.wire == 2) { "预期 protobuf 字符串字段" }
        return Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, field.payloadStart, field.end - field.payloadStart))
                .toString()
    }

    private fun fields(start: Int, end: Int): List<Field> {
        require(start in 0..end && end <= bytes.size) { "protobuf 字段范围无效" }
        var offset = start
        val result = ArrayList<Field>()

        fun readVarint(): Long {
            var value = 0L
            for (index in 0..9) {
                require(offset < end) { "protobuf 变长整数被截断" }
                val byte = bytes[offset++].toInt() and 0xff
                require(index != 9 || byte <= 1) { "protobuf 变长整数溢出" }
                value = value or ((byte and 0x7f).toLong() shl (index * 7))
                if (byte < 0x80) return value
            }
            throw IllegalArgumentException("protobuf 变长整数过长")
        }

        fun advance(length: Int) {
            require(length in 0..(end - offset)) { "protobuf 字段内容被截断" }
            offset += length
        }

        while (offset < end) {
            require(++parsedFields <= MAX_FIELDS) { "protobuf 字段过多" }
            val fieldStart = offset
            val tag = readVarint()
            require(tag ushr 3 in 1L..0x1fffffffL) { "protobuf 字段编号无效" }
            val number = (tag ushr 3).toInt()
            val wire = (tag and 7).toInt()
            val keyEnd = offset
            var payloadStart = offset
            when (wire) {
                0 -> readVarint()
                1 -> advance(8)
                2 -> {
                    val length = readVarint()
                    require(length >= 0 && length <= end - offset) { "protobuf 字段内容被截断" }
                    payloadStart = offset
                    offset += length.toInt()
                }
                5 -> advance(4)
                else -> throw IllegalArgumentException("protobuf 字段类型不受支持")
            }
            result.add(Field(number, wire, fieldStart, keyEnd, payloadStart, offset))
        }
        return result
    }

    private companion object {
        const val MAX_FIELDS = 50_000
    }
}
