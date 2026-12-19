package com.x.feature.wechat

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** 把接口返回的 WAV / MP3 / M4A 等音频解码并转换为微信 SILK 语音。 */
internal object ApiAudioCodec {
    data class Result(val silk: File, val duration: Int)

    private val lock = Any()
    private const val RECORDER = "com.tencent.mm.modelvoice.MediaRecorder"
    private val SILK_MAGIC = "#!SILK_V3".toByteArray()

    fun convert(
            source: File,
            directory: File,
            loader: ClassLoader,
            check: () -> Unit = {},
            progress: (String, Float?) -> Unit = { _, _ -> }
    ): Result = synchronized(lock) {
        check()
        if (!directory.isDirectory && !directory.mkdirs()) error("无法创建语音缓存目录")
        progress("正在解码音频", 0.25f)
        val head = ByteArray(16)
        val read = source.inputStream().use { it.read(head) }
        val pcm = if (read > 0 && SilkAudio.header(head.copyOf(read)) > 0) decodeSilk(source, loader, check)
        else decode(source, check, progress)
        check()
        val duration = PcmAudio.duration(pcm)
        require(duration in 1..60_000) { "语音超过 60 秒，请缩短内容后重新生成" }
        val target = File(directory, "voice.silk")
        progress("正在转换微信语音", 0.6f)
        try {
            encode(pcm, target, loader, check) { ratio ->
                progress("正在转换微信语音 ${(ratio * 100).toInt()}%", 0.6f + 0.38f * ratio)
            }
            check()
            SilkAudio.frames(target.readBytes())
            Result(target, duration)
        } catch (failure: Throwable) {
            target.delete()
            throw failure
        }
    }

    private fun decode(source: File, check: () -> Unit, progress: (String, Float?) -> Unit): ByteArray {
        progress("正在解码音频", 0.35f)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(source.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("接口返回的链接不是可解码音频")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                require(format.getLong(MediaFormat.KEY_DURATION) <= 60_500_000) { "语音超过 60 秒，请缩短内容后重新生成" }
            }
            val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            if (mime == "audio/raw") {
                val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else AudioFormat.ENCODING_PCM_16BIT
                require(encoding in setOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_FLOAT)) {
                    "不支持此 WAV 采样格式"
                }
                val sink = PcmAudio(format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT), encoding == AudioFormat.ENCODING_PCM_FLOAT)
                val buffer = java.nio.ByteBuffer.allocate(256 * 1024)
                while (true) {
                    check()
                    buffer.clear()
                    val count = extractor.readSampleData(buffer, 0)
                    if (count < 0) break
                    val bytes = ByteArray(count)
                    buffer.position(0)
                    buffer.get(bytes)
                    sink.append(bytes)
                    extractor.advance()
                }
                return sink.finish()
            }
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            var inputEnded = false
            var outputEnded = false
            var normalizer: PcmAudio? = null
            var configured: Triple<Int, Int, Int>? = null
            val info = MediaCodec.BufferInfo()
            val deadline = System.nanoTime() + 90_000_000_000L
            while (!outputEnded) {
                check()
                require(System.nanoTime() < deadline) { "音频解码超时" }
                if (!inputEnded) {
                    val index = decoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val buffer = requireNotNull(decoder.getInputBuffer(index)).apply { clear() }
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime.coerceAtLeast(0), 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val output = decoder.outputFormat
                    val encoding = if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else AudioFormat.ENCODING_PCM_16BIT
                    require(encoding in setOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_FLOAT)) {
                        "不支持此音频采样格式"
                    }
                    val next = Triple(output.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                            output.getInteger(MediaFormat.KEY_CHANNEL_COUNT), encoding)
                    require(configured == null || configured == next) { "音频中途改变采样格式" }
                    configured = next
                    if (normalizer == null) {
                        normalizer = PcmAudio(next.first, next.second, encoding == AudioFormat.ENCODING_PCM_FLOAT)
                    }
                } else if (index >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val output = requireNotNull(decoder.getOutputBuffer(index))
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size)
                            output.get(bytes)
                            val sink = normalizer ?: PcmAudio(format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)).also { normalizer = it }
                            sink.append(bytes)
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        decoder.releaseOutputBuffer(index, false)
                    }
                }
            }
            return requireNotNull(normalizer) { "未解码到音频" }.finish()
        } catch (failure: IllegalArgumentException) {
            throw IllegalStateException("音频无法解码，请检查接口返回内容与格式", failure)
        } finally {
            codec?.let { used ->
                try { used.stop() } catch (_: IllegalStateException) { }
                try { used.release() } catch (_: IllegalStateException) { }
            }
            extractor.release()
        }
    }

    private fun encode(
            pcm: ByteArray,
            target: File,
            loader: ClassLoader,
            check: () -> Unit,
            progress: (Float) -> Unit = {}
    ) {
        val type = Class.forName(RECORDER, true, loader)
        val init = type.getDeclaredMethod("SilkEncInit", Integer.TYPE, Integer.TYPE, Integer.TYPE, java.lang.Long.TYPE)
        val encode = type.getDeclaredMethod("SilkDoEnc", ByteArray::class.java, java.lang.Short.TYPE,
                ByteArray::class.java, ShortArray::class.java, java.lang.Boolean.TYPE, java.lang.Long.TYPE)
        val release = type.getDeclaredMethod("SilkEncUnInit", java.lang.Long.TYPE)
        val handle = (invoke(init, PcmAudio.SAMPLE_RATE, 16000, 4, 0L) as Number).toLong()
        check(handle != 0L) { "微信 SILK 编码器未就绪" }
        try {
            target.outputStream().buffered().use { output ->
                val frame = ByteArray(640)
                val encoded = ByteArray(4096)
                val length = ShortArray(1)
                var position = 0
                var header = false
                var reported = 0
                while (position < pcm.size) {
                    check()
                    frame.fill(0)
                    val count = minOf(frame.size, pcm.size - position)
                    System.arraycopy(pcm, position, frame, 0, count)
                    length[0] = 0
                    val status = (invoke(encode, frame, frame.size.toShort(), encoded, length, false, handle) as Number).toInt()
                    check(status == 0) { "微信 SILK 编码失败（$status）" }
                    val bytes = length[0].toInt()
                    check(bytes in 0..encoded.size) { "SILK 编码长度无效" }
                    if (bytes > 0) {
                        if (!header) {
                            if (SilkAudio.header(encoded.copyOf(bytes)) == 0) output.write(SILK_MAGIC)
                            header = true
                        }
                        output.write(encoded, 0, bytes)
                    }
                    position += count
                    if (position - reported >= (pcm.size / 50).coerceAtLeast(1)) {
                        reported = position
                        progress(position.toFloat() / pcm.size)
                    }
                }
                check(header) { "未编码到语音数据" }
            }
        } finally {
            invoke(release, handle)
        }
    }

    private fun decodeSilk(source: File, loader: ClassLoader, check: () -> Unit): ByteArray {
        val data = source.readBytes()
        SilkAudio.frames(data)
        val type = Class.forName(RECORDER, true, loader)
        val init = type.getDeclaredMethod("SilkDecInit", Integer.TYPE, ByteArray::class.java, Integer.TYPE, java.lang.Long.TYPE)
        val decode = type.getDeclaredMethod("SilkDoDec", ByteArray::class.java, java.lang.Short.TYPE, java.lang.Long.TYPE)
        val release = type.getDeclaredMethod("SilkDecUnInit", java.lang.Long.TYPE)
        val handle = (invoke(init, PcmAudio.SAMPLE_RATE, data, data.size, 0L) as Number).toLong()
        check(handle != 0L) { "SILK 音频解码失败" }
        try {
            val sink = PcmAudio(PcmAudio.SAMPLE_RATE, 1)
            val frame = ByteArray(640)
            repeat(3001) {
                check()
                val status = (invoke(decode, frame, 320.toShort(), handle) as Number).toInt()
                if (status <= 0) return sink.finish()
                sink.append(frame)
            }
            error("语音超过 60 秒，请缩短内容后重新生成")
        } finally {
            invoke(release, handle)
        }
    }

    private fun invoke(method: Method, vararg args: Any?): Any? =
            try {
                method.invoke(null, *args)
            } catch (failure: InvocationTargetException) {
                throw IllegalStateException("微信音频处理失败（${failure.targetException.javaClass.simpleName}）")
            }
}
