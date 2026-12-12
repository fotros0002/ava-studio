package com.ava.studio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.encoding.WavStreamWriter
import com.ava.studio.audio.processing.AudioDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Round-trip: WAV encode -> real decoder -> PCM, and PCM -> WAV duration checks.
 * Exercises the streamed WAV parser (QA fix for the OOM-prone readBytes path).
 */
@RunWith(AndroidJUnit4::class)
class AudioDecoderInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sineWav(file: File, sampleRate: Int, channels: Int, seconds: Double) {
        val writer = WavStreamWriter(file, sampleRate, channels)
        val frames = (sampleRate * seconds).toInt()
        var f = 0
        while (f < frames) {
            val block = minOf(2048, frames - f)
            val pcm = ShortArray(block * channels) { i ->
                val frame = i / channels
                (18000 * sin(2 * PI * 440.0 * (f + frame) / sampleRate)).toInt().toShort()
            }
            writer.encode(pcm, pcm.size)
            f += block
        }
        writer.close()
    }

    @Test
    fun wavRoundTripPreservesRateChannelsDuration() = runBlocking {
        val wav = File(context.cacheDir, "rt.wav")
        sineWav(wav, 48000, 1, 1.5)
        val decoder = AudioDecoder(context)
        val decoded = decoder.decode(wav.absolutePath)
        assertEquals(48000, decoded.sampleRate)
        assertEquals(1, decoded.channels)
        assertEquals("duration", 1500.0, decoded.durationMs.toDouble(), 20.0)
        assertTrue("peaks must be produced", decoded.peaks.isNotEmpty())
        assertTrue("pcm temp file exists", decoded.pcmFile.exists())
        // PCM payload: 1.5s mono 16-bit
        val expectedPcmBytes = 1.5 * 48000 * 2
        assertTrue(
            "pcm size=${decoded.pcmFile.length()}",
            decoded.pcmFile.length() in (expectedPcmBytes * 0.98).toLong()..(expectedPcmBytes * 1.02).toLong()
        )
        // JUnit4 test methods must return void — assert the cleanup too.
        assertTrue(decoded.pcmFile.delete())
        assertTrue(wav.delete())
    }

    @Test
    fun mp3RoundTripDecodesThroughPlatformCodec() = runBlocking {
        // PCM -> MP3 (native LAME) -> decode with MediaCodec.
        val mp3 = File(context.cacheDir, "rt.mp3")
        val encoder = com.ava.studio.audio.encoding.StreamingMp3Encoder(
            mp3.outputStream(), 48000, 1, 192
        )
        val frames = 48000
        val pcm = ShortArray(frames) { f ->
            (18000 * sin(2 * PI * 440.0 * f / 48000)).toInt().toShort()
        }
        encoder.encode(pcm, frames)
        encoder.close()

        val decoder = AudioDecoder(context)
        val decoded = decoder.decode(mp3.absolutePath)
        assertEquals(48000, decoded.sampleRate)
        assertEquals(1, decoded.channels)
        assertEquals("duration", 1000.0, decoded.durationMs.toDouble(), 60.0)
        assertTrue(decoded.pcmFile.delete())
        assertTrue(mp3.delete())
    }

    @Test
    fun corruptFileFailsWithExceptionNotCrash() = runBlocking {
        val junk = File(context.cacheDir, "junk.mp3")
        junk.writeBytes(ByteArray(512) { (it % 7).toByte() })
        val decoder = AudioDecoder(context)
        var failed = false
        try {
            decoder.decode(junk.absolutePath)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("corrupt input must raise a catchable error", failed)
        assertTrue(junk.delete())
    }

    @Test
    fun invalidWavHeaderRaisesCleanError() = runBlocking {
        val bad = File(context.cacheDir, "bad.wav")
        bad.writeBytes("NOTAWAVEFILE----".toByteArray())
        val decoder = AudioDecoder(context)
        var failed = false
        try {
            decoder.decode(bad.absolutePath)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(bad.delete())
    }
}
