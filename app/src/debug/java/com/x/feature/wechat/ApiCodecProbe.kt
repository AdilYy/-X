package com.x.feature.wechat

import com.x.api.PcmAudio
import com.x.api.SilkAudio
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Debug 中虚构音频的 MP3 与 SILK 转换探针。 */
object ApiCodecProbe {
    @JvmStatic fun main(args: Array<String>) {
        val status = try {
            val directory = File(args.single())
            System.load(File(directory, "libwechatvoicesilk.so").absolutePath)
            val samples = 50003
            val pcm = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            repeat(samples) { pcm.putShort((sin(it * 2 * PI * 440 / 16000) * 12000).toInt().toShort()) }
            val source = File(directory, "source.wav").apply { writeBytes(PcmAudio.wav(pcm.array())) }
            val firstDir = File(directory, "from-wav").apply { mkdirs() }
            val first = ApiAudioCodec.convert(source, firstDir, javaClass.classLoader!!, {}, { text, fraction -> println("wavStage=$text $fraction") })
            check(first.duration in 3100..3200)
            val mp3 = File(directory, "source.mp3")
            check(mp3.isFile && mp3.length() > 0) { "缺少虚构 MP3 样本" }
            val secondDir = File(directory, "from-mp3").apply { mkdirs() }
            val second = ApiAudioCodec.convert(mp3, secondDir, javaClass.classLoader!!, {}, { text, fraction -> println("mp3Stage=$text $fraction") })
            val frames = SilkAudio.frames(second.silk.readBytes())
            check(second.duration in 3000..3500 && frames in 145..180)
            val roundTrip = ApiAudioCodec.convert(second.silk, File(directory, "from-silk").apply { mkdirs() }, javaClass.classLoader!!, {}, { text, fraction -> println("silkStage=$text $fraction") })
            check(roundTrip.duration in 3000..3500)
            val decoded = ByteBuffer.wrap(roundTrip.preview.readBytes()).order(ByteOrder.LITTLE_ENDIAN).apply { position(44) }
            var energy = 0.0
            var crossings = 0
            var previous = 0
            val decodedSamples = decoded.remaining() / 2
            while (decoded.hasRemaining()) {
                val sample = decoded.short.toInt()
                energy += sample.toDouble() * sample
                if (previous <= 0 && sample > 0) crossings++
                previous = sample
            }
            val rms = kotlin.math.sqrt(energy / decodedSamples)
            val frequency = crossings * 16000.0 / decodedSamples
            check(rms in 1000.0..15000.0 && frequency in 400.0..480.0) { "音频往返后的波形无效：rms=$rms，hz=$frequency" }
            println("{\"ok\":true,\"wavMs\":${first.duration},\"mp3Ms\":${second.duration},\"silkMs\":${roundTrip.duration},\"silkFrames\":$frames,\"silkBytes\":${second.silk.length()},\"roundTripRms\":$rms,\"roundTripHz\":$frequency}")
            0
        } catch (failure: Throwable) { failure.printStackTrace(); 1 }
        System.out.flush()
        kotlin.system.exitProcess(status)
    }
}
