package com.x.api

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmAudioTest {
    @Test fun stereoDownmixAndResamplingAreIndependentOfChunkBoundaries() {
        val input = ByteBuffer.allocate(48000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(48000) { input.putShort(10000); input.putShort(20000) }
        val whole = PcmAudio(48000, 2).apply { append(input.array()) }.finish()
        val chunks = PcmAudio(48000, 2)
        input.array().asList().chunked(997).forEach { chunks.append(it.toByteArray()) }
        assertArrayEquals(whole, chunks.finish())
        assertEquals(16000 * 2, whole.size)
        assertEquals(1000, PcmAudio.duration(whole))
        assertEquals(15000, ByteBuffer.wrap(whole).order(ByteOrder.LITTLE_ENDIAN).short.toInt())
    }

    @Test fun floatInputClampsAndWavPreservesActualPcm() {
        val bytes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putFloat(2f).putFloat(-2f).putFloat(Float.NaN).array()
        val pcm = PcmAudio(16000, 1, true).apply { append(bytes) }.finish()
        assertEquals(32767, ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).short.toInt())
        val wav = PcmAudio.wav(pcm)
        assertEquals("RIFF", String(wav, 0, 4))
        assertArrayEquals(pcm, wav.copyOfRange(44, wav.size))
    }

    @Test fun incompleteSamplesAndOverlongAudioAreRejected() {
        assertTrue(runCatching { PcmAudio(16000, 1).apply { append(byteArrayOf(1)) }.finish() }.isFailure)
        assertTrue(runCatching { PcmAudio(16000, 1).append(ByteArray(16000 * 60 * 2 + 2)) }.isFailure)
    }

    @Test fun silkFrameValidationRejectsTruncationAndRecognizesWechatHeader() {
        val good = byteArrayOf(2) + "#!SILK_V3".toByteArray() + byteArrayOf(3, 0, 7, 8, 9, 2, 0, 1, 2)
        assertEquals(2, SilkAudio.frames(good))
        assertTrue(runCatching { SilkAudio.frames(good.dropLast(1).toByteArray()) }.isFailure)
        assertTrue(runCatching { SilkAudio.frames("#!SILK_V3".toByteArray()) }.isFailure)
    }
}
