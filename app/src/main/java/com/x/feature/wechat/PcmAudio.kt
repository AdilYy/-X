package com.x.feature.wechat

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** 单声道 16 kHz PCM 的采样与时长。 */
internal class PcmAudio(private val rate: Int, private val channels: Int, private val floating: Boolean = false) {
    private val output = ByteArrayOutputStream()
    private var remainder = ByteArray(0)
    private var inputSamples = 0L
    private var nextPosition = 0L
    private var previous = 0.0

    init {
        require(rate in 8000..192000 && channels in 1..8) { "不支持此音频采样率或声道数" }
    }

    fun append(bytes: ByteArray) {
        val data = remainder + bytes
        val frameSize = channels * if (floating) 4 else 2
        val complete = data.size / frameSize * frameSize
        val buffer = ByteBuffer.wrap(data, 0, complete).order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.remaining() >= frameSize) {
            var sum = 0.0
            repeat(channels) {
                sum += if (floating) {
                    buffer.float.toDouble().takeIf { it.isFinite() }?.coerceIn(-1.0, 1.0)?.times(32767) ?: 0.0
                } else {
                    buffer.short.toDouble()
                }
            }
            sample(sum / channels)
        }
        remainder = data.copyOfRange(complete, data.size)
    }

    private fun sample(current: Double) {
        val position = inputSamples * SAMPLE_RATE
        while (nextPosition <= position) {
            val fraction = if (inputSamples == 0L) 1.0
            else (nextPosition - (inputSamples - 1) * SAMPLE_RATE).toDouble() / SAMPLE_RATE
            val value = (previous + (current - previous) * fraction).roundToInt().coerceIn(-32768, 32767)
            require(output.size() / 2 < SAMPLE_RATE * 60) { "语音超过 60 秒，请缩短内容后重新生成" }
            output.write(value and 255)
            output.write(value shr 8 and 255)
            nextPosition += rate
        }
        previous = current
        inputSamples++
    }

    fun finish(): ByteArray {
        require(remainder.isEmpty()) { "音频采样数据不完整" }
        require(output.size() > 0) { "未解码到有效音频" }
        return output.toByteArray()
    }

    companion object {
        const val SAMPLE_RATE = 16000

        fun duration(pcm: ByteArray): Int =
                ((pcm.size / 2L * 1000 + SAMPLE_RATE - 1) / SAMPLE_RATE).toInt()

        fun wav(pcm: ByteArray): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(pcm.size)
            put(pcm)
        }.array()
    }
}

/** 微信 SILK 文件头与数据帧校验。 */
internal object SilkAudio {
    private val magic = "#!SILK_V3".toByteArray()

    fun header(data: ByteArray): Int {
        val offset = if (data.firstOrNull() == 2.toByte()) 1 else 0
        return if (data.size >= offset + magic.size && magic.indices.all { data[offset + it] == magic[it] }) {
            offset + magic.size
        } else 0
    }

    fun frames(data: ByteArray): Int {
        var position = header(data)
        require(position > 0) { "SILK 文件头无效" }
        var frames = 0
        while (position < data.size) {
            require(position + 2 <= data.size) { "SILK 帧长度不完整" }
            val length = (data[position].toInt() and 255) or ((data[position + 1].toInt() and 255) shl 8)
            position += 2
            if (length == 65535 && position == data.size) break
            require(length in 1..4096 && position + length <= data.size) { "SILK 数据帧无效" }
            position += length
            frames++
        }
        require(frames > 0) { "SILK 音频没有有效数据帧" }
        return frames
    }
}
