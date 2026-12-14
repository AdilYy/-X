package com.x.feature.wechat

import com.x.feature.wechat.ProtoReader.Field
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** 保留未知字段和原始编码的 protobuf 广告响应编辑。 */
internal object AdWireMessage {
    const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_DEPTH = 12
    data class Result(val bytes: ByteArray, val matched: Int, val changed: Int)
    private data class Rewrite(val bytes: ByteArray?, val matched: Int, val changed: Int)

    fun clean(bytes: ByteArray, article: Boolean): Result {
        require(bytes.size <= MAX_BYTES) { "响应超出处理上限" }
        val reader = ProtoReader(bytes)
        val result = rewrite(bytes, reader.fields(), 0, bytes.size, 0, article, reader)
        return Result(result.bytes ?: bytes, result.matched, result.changed)
    }

    private fun rewrite(bytes: ByteArray, fields: List<Field>, start: Int, end: Int,
                        depth: Int, article: Boolean, reader: ProtoReader): Rewrite {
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
                    val nested = try { reader.fields(field) }
                        catch (_: IllegalArgumentException) { null }
                    if (nested != null) {
                        if (!article && isCreativeEntry(bytes, nested, reader)) {
                            matches++
                            changes++
                            remove = true
                        } else {
                            val result = rewrite(bytes, nested, field.payloadStart, field.end,
                                    depth + 1, article, reader)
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

    private fun isCreativeEntry(bytes: ByteArray, fields: List<Field>, reader: ProtoReader): Boolean {
        val creative = fields.singleOrNull { it.number == 91 && it.wire == 2 } ?: return false
        val inner = try { reader.fields(creative) }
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

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var current = value
        while (current >= 128) {
            out.write((current.toInt() and 127) or 128)
            current = current ushr 7
        }
        out.write(current.toInt())
    }
}
