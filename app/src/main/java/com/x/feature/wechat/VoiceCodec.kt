package com.x.feature.wechat

import android.media.AudioFormat
import android.media.AudioTrack
import com.x.core.XLog
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

private const val TAG = "X/VoiceCodec"
private const val SILK_CLASS = "com.tencent.mm.modelvoice.MediaRecorder"
private const val MP3_CLASS = "com.tencent.mm.plugin.appbrand.media.encode.Mp3EncodeJni"
private const val FALLBACK_SAMPLE_RATE = 24_000
private const val MP3_BITRATE = 64
private const val FRAME_MILLIS = 20
private const val MAX_FRAMES = 65_000 / FRAME_MILLIS
private val SILK_MAGIC = "#!SILK_V3".toByteArray()

/** 复用宿主 SILK 解码与 MP3 编码把语音转成 MP3。 */
object VoiceCodec {

    private val lock = Any()
    private var probed = false
    private var usable = false
    private var sampleRateMethod: Method? = null
    private var initMethod: Method? = null
    private var decodeMethod: Method? = null
    private var releaseMethod: Method? = null
    private var mp3Init: Method? = null
    private var mp3Encode: Method? = null
    private var mp3Flush: Method? = null
    private var mp3Close: Method? = null
    private var mp3Buffer: ByteArray? = null

    /** 探测宿主 SILK 与 MP3 编解码是否可用。 */
    fun isUsable(loader: ClassLoader?): Boolean {
        if (loader == null) return false
        return synchronized(lock) {
            if (probed && usable) return@synchronized true
            try {
                val silk = Class.forName(SILK_CLASS, true, loader)
                sampleRateMethod = silk.getDeclaredMethod(
                        "SilkGetEncSampleRate", ByteArray::class.java, java.lang.Long.TYPE)
                initMethod = silk.getDeclaredMethod(
                        "SilkDecInit", java.lang.Integer.TYPE, ByteArray::class.java,
                        java.lang.Integer.TYPE, java.lang.Long.TYPE)
                decodeMethod = silk.getDeclaredMethod(
                        "SilkDoDec", ByteArray::class.java, java.lang.Short.TYPE, java.lang.Long.TYPE)
                releaseMethod = silk.getDeclaredMethod("SilkDecUnInit", java.lang.Long.TYPE)
                val mp3 = Class.forName(MP3_CLASS, true, loader)
                mp3Init = mp3.getDeclaredMethod(
                        "init", java.lang.Integer.TYPE, java.lang.Integer.TYPE,
                        java.lang.Integer.TYPE, java.lang.Integer.TYPE, java.lang.Integer.TYPE)
                mp3Encode = mp3.getDeclaredMethod(
                        "encode", ShortArray::class.java, ShortArray::class.java,
                        java.lang.Integer.TYPE, ByteArray::class.java)
                mp3Flush = mp3.getDeclaredMethod("flush", ByteArray::class.java)
                mp3Close = mp3.getDeclaredMethod("close")
                mp3.getDeclaredMethod("getVersion").invoke(null)
                for (method in listOf(sampleRateMethod, initMethod, decodeMethod, releaseMethod,
                        mp3Init, mp3Encode, mp3Flush, mp3Close)) method?.isAccessible = true
                usable = true
                probed = true
                XLog.i(TAG, "宿主编解码可用")
                true
            } catch (t: Throwable) {
                usable = false
                XLog.w(TAG, "宿主编解码不可用：${t.message}")
                false
            }
        }
    }

    /** 把源语音文件转码成 MP3 文件。 */
    fun silkToMp3(source: File, target: File, loader: ClassLoader?): Boolean {
        if (!isUsable(loader)) return false
        return try {
            val data = source.readBytes()
            if (data.size < 2) return false
            val sampleRate = resolveSampleRate(data)
            val headerOffset = silkHeaderLength(data)
            val offsets = if (headerOffset > 0) intArrayOf(0, headerOffset) else intArrayOf(0)
            var best: Attempt? = null
            for (offset in offsets) {
                val attempt = decode(data, offset, sampleRate)
                if (best == null || attempt.samples > best.samples) best = attempt
                if (attempt.samples >= sampleRate / 2) break
            }
            val chosen = best ?: return false
            if (chosen.samples <= 0) return false
            encode(chosen.pcm, sampleRate, target)
            if (!target.isFile || target.length() <= 0L) {
                target.delete()
                return false
            }
            XLog.i(TAG, "语音转码完成：${data.size} 字节 → ${chosen.samples} 采样")
            true
        } catch (t: Throwable) {
            target.delete()
            XLog.w(TAG, "语音转码失败：${t.message}")
            false
        }
    }

    private fun resolveSampleRate(data: ByteArray): Int = try {
        val value = invokeInt(sampleRateMethod, byteArrayOf(data[0]), 0L)
        if (value > 0) value else FALLBACK_SAMPLE_RATE
    } catch (t: Throwable) {
        FALLBACK_SAMPLE_RATE
    }

    private fun decode(data: ByteArray, offset: Int, sampleRate: Int): Attempt {
        val payload = if (offset == 0) data else data.copyOfRange(offset, data.size)
        val handle = invokeLong(initMethod, sampleRate, payload, payload.size, 0L)
        if (handle == 0L) return Attempt(ByteArray(0), 0)
        val frameSamples = maxOf(1, sampleRate * FRAME_MILLIS / 1000)
        val pcm = ByteArray(frameSamples * 2)
        val output = ByteArrayOutputStream(frameSamples * 2 * 32)
        var samples = 0
        try {
            for (frame in 0 until MAX_FRAMES) {
                val got = invokeInt(decodeMethod, pcm, frameSamples.toShort(), handle)
                if (got <= 0) break
                output.write(pcm, 0, frameSamples * 2)
                samples += frameSamples
            }
        } finally {
            try {
                invokeInt(releaseMethod, handle)
            } catch (_: Throwable) {
            }
        }
        return Attempt(output.toByteArray(), samples)
    }

    private fun encode(pcm: ByteArray, sampleRate: Int, target: File) {
        val frameSamples = maxOf(1, sampleRate * FRAME_MILLIS / 1000)
        val total = pcm.size / 2
        val output = BufferedOutputStream(FileOutputStream(target), 64 * 1024)
        try {
            synchronized(lock) {
                initEncoder(sampleRate)
                try {
                    var index = 0
                    while (index < total) {
                        val count = minOf(frameSamples, total - index)
                        val shorts = toShorts(pcm, index, count)
                        val buffer = mp3Buffer ?: return
                        val encoded = invokeInt(mp3Encode, shorts, shorts, count, buffer)
                        if (encoded > 0) output.write(buffer, 0, minOf(encoded, buffer.size))
                        index += count
                    }
                } finally {
                    val buffer = mp3Buffer
                    if (buffer != null) {
                        val encoded = invokeInt(mp3Flush, buffer)
                        if (encoded > 0) output.write(buffer, 0, minOf(encoded, buffer.size))
                    }
                    invokeVoid(mp3Close)
                }
            }
        } finally {
            try {
                output.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun initEncoder(sampleRate: Int) {
        if (invokeInt(mp3Init, sampleRate, 1, sampleRate, MP3_BITRATE, 5) == -1) {
            throw IOException("MP3 编码器初始化失败")
        }
        if (mp3Buffer == null) mp3Buffer = ByteArray(mp3BufferSize(sampleRate))
    }

    private fun toShorts(pcm: ByteArray, offsetSamples: Int, count: Int): ShortArray {
        val data = ShortArray(count)
        for (index in 0 until count) {
            val position = (offsetSamples + index) * 2
            val low = pcm[position].toInt() and 0xFF
            val high = pcm[position + 1].toInt() and 0xFF
            data[index] = (low or (high shl 8)).toShort()
        }
        return data
    }

    private fun mp3BufferSize(sampleRate: Int): Int {
        var min = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) min = 4096
        return (min * 1.25).toInt() + 7200
    }

    private fun silkHeaderLength(data: ByteArray): Int {
        val start = if (data.isNotEmpty() && data[0] == 0x02.toByte()) 1 else 0
        if (data.size < start + SILK_MAGIC.size) return 0
        for (index in SILK_MAGIC.indices) {
            if (data[start + index] != SILK_MAGIC[index]) return 0
        }
        return start + SILK_MAGIC.size
    }

    private fun invokeInt(method: Method?, vararg args: Any?): Int {
        val value = call(method, args)
        return if (value is Number) value.toInt() else -1
    }

    private fun invokeLong(method: Method?, vararg args: Any?): Long {
        val value = call(method, args)
        return if (value is Number) value.toLong() else 0L
    }

    private fun invokeVoid(method: Method?, vararg args: Any?) {
        call(method, args)
    }

    private fun call(method: Method?, args: Array<out Any?>): Any? {
        if (method == null) throw IOException("编解码方法缺失")
        return try {
            method.invoke(null, *args)
        } catch (e: InvocationTargetException) {
            throw asException(e.cause)
        }
    }

    private fun asException(cause: Throwable?): Exception =
            if (cause is Exception) cause
            else IOException(cause?.toString() ?: "native 调用失败", cause)

    private data class Attempt(val pcm: ByteArray, val samples: Int)
}
