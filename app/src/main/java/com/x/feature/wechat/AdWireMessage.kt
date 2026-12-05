package com.x.feature.wechat

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** 保留未知字段和原始编码的 protobuf 广告响应编辑。 */
internal object AdWireMessage {
    const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_DEPTH = 12
    private const val MAX_FIELDS = 50_000
    data class Result(val bytes: ByteArray, val matched: Int, val changed: Int)
    private data class Field(val number: Int, val wire: Int, val start: Int, val keyEnd: Int,
                             val payloadStart: Int, val end: Int)
    private data class Rewrite(val bytes: ByteArray?, val matched: Int, val changed: Int)
    private class Budget { var fields = 0 }

    fun clean(bytes: ByteArray, article: Boolean): Result {
        require(bytes.size <= MAX_BYTES) { "响应超出处理上限" }
        val budget = Budget()
        val fields = parse(bytes, 0, bytes.size, budget)
        val result = rewrite(bytes, fields, 0, bytes.size, 0, article, budget)
        return Result(result.bytes ?: bytes, result.matched, result.changed)
    }

    private fun rewrite(bytes: ByteArray, fields: List<Field>, start: Int, end: Int,
                        depth: Int, article: Boolean, budget: Budget): Rewrite {
        var out: ByteArrayOutputStream? = null
        var copied = start
        var matches = 0
        var changes = 0
        for (field in fields) {
            var replacement: ByteArray? = null
            var remove = false
            if (field.wire == 2) {
                val inspectText = !article || depth == 1 && field.number == 3
                val inspectMessage = depth < MAX_DEPTH && (!article || depth == 0 && field.number == 2)
                if (!inspectText && !inspectMessage) continue
                val text = if (inspectText) jsonText(bytes, field.payloadStart, field.end) else null
                val edit = text?.let { AdPayloadCleaner.response(it) }
                if (edit != null) {
                    matches += edit.matched
                    changes += edit.changed
                    if (edit.changed > 0) replacement = edit.text.toByteArray(Charsets.UTF_8)
                } else if (inspectMessage) {
                    val nested = try { parse(bytes, field.payloadStart, field.end, budget) }
                        catch (_: IllegalArgumentException) { null }
                    if (nested != null) {
                        if (!article && isCreativeEntry(bytes, nested, budget)) {
                            matches++
                            changes++
                            remove = true
                        } else {
                            val result = rewrite(bytes, nested, field.payloadStart, field.end,
                                    depth + 1, article, budget)
                            matches += result.matched
                            changes += result.changed
                            if (result.changed > 0) replacement = result.bytes
                        }
                    }
                }
            }
            if (remove || replacement != null) {
                val output = out ?: ByteArrayOutputStream(end - start).also { out = it }
                output.write(bytes, copied, field.start - copied)
                if (!remove) {
                    val value = checkNotNull(replacement)
                    output.write(bytes, field.start, field.keyEnd - field.start)
                    writeVarint(output, value.size.toLong())
                    output.write(value)
                }
                copied = field.end
            }
        }
        out?.write(bytes, copied, end - copied)
        return Rewrite(out?.toByteArray(), matches, changes)
    }

    private fun isCreativeEntry(bytes: ByteArray, fields: List<Field>, budget: Budget): Boolean {
        val creative = fields.singleOrNull { it.number == 91 && it.wire == 2 } ?: return false
        val inner = try { parse(bytes, creative.payloadStart, creative.end, budget) }
            catch (_: IllegalArgumentException) { return false }
        val name = inner.singleOrNull { it.number == 1 && it.wire == 2 } ?: return false
        val content = inner.singleOrNull { it.number == 2 && it.wire == 2 } ?: return false
        if (name.end - name.payloadStart !in 9..256 ||
                !AdPayloadCleaner.isCreativeName(bytes.copyOfRange(name.payloadStart, name.end))) return false
        val text = jsonText(bytes, content.payloadStart, content.end) ?: return false
        return "\"weixinadinfo\"" in text || "\"ad_posid\"" in text
    }

    private fun jsonText(bytes: ByteArray, start: Int, end: Int): String? {
        val length = end - start
        if (length == 0 || length > AdPayloadCleaner.MAX_JSON_CHARS * 3 ||
                bytes[start].toInt() !in listOf(32, 9, 10, 13, 123)) return null
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, start, length)).toString()
        } catch (_: Exception) { null }
    }

    private fun parse(bytes: ByteArray, start: Int, end: Int, budget: Budget): List<Field> {
        val result = ArrayList<Field>()
        var offset = start
        fun varint(): Long {
            var value = 0L
            for (index in 0..9) {
                require(offset < end) { "截断的变长整数" }
                val byte = bytes[offset++].toInt() and 255
                require(index != 9 || byte <= 1) { "变长整数溢出" }
                value = value or ((byte and 127).toLong() shl (index * 7))
                if (byte < 128) return value
            }
            throw IllegalArgumentException("变长整数溢出")
        }
        while (offset < end) {
            require(++budget.fields <= MAX_FIELDS) { "字段数超出处理上限" }
            val start = offset
            val key = varint()
            require(key > 0 && key ushr 3 in 1..0x1fffffffL) { "无效字段编号" }
            val wire = (key and 7).toInt()
            val keyEnd = offset
            var payloadStart = offset
            when (wire) {
                0 -> varint()
                1 -> { require(end - offset >= 8); offset += 8 }
                2 -> {
                    val length = varint()
                    require(length >= 0 && length <= end - offset) { "截断的消息字段" }
                    payloadStart = offset
                    offset += length.toInt()
                }
                5 -> { require(end - offset >= 4); offset += 4 }
                else -> throw IllegalArgumentException("不支持的字段类型")
            }
            result.add(Field((key ushr 3).toInt(), wire, start, keyEnd, payloadStart, offset))
        }
        return result
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var current = value
        while (current >= 128) {
            out.write((current.toInt() and 127) or 128)
            current = current ushr 7
        }
        out.write(current.toInt())
    }
}
