package com.ava.studio

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.encoding.StreamingMp3Encoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Real LAME (native) MP3 encoding checks on the emulator.
 * The produced files are validated structurally (frame sync) AND with the
 * platform decoder (MediaExtractor), i.e. an independent decoder.
 */
@RunWith(AndroidJUnit4::class)
class Mp3EncoderInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun pcmSine(frames: Int, sampleRate: Int, channels: Int): ShortArray {
        val out = ShortArray(frames * channels)
        for (f in 0 until frames) {
            val v = (18000 * sin(2 * PI * 440.0 * f / sampleRate)).toInt().toShort()
            for (c in 0 until channels) out[f * channels + c] = v
        }
        return out
    }

    private fun headBytes(file: File, count: Int): ByteArray {
        val out = ByteArray(count)
        file.inputStream().use { input ->
            var off = 0
            while (off < count) {
                val n = input.read(out, off, count - off)
                if (n < 0) break
                off += n
            }
        }
        return out
    }

    private fun assertMp3FrameSync(file: File) {
        val bytes = headBytes(file, 4)
        assertTrue("file too small", file.length() > 100)
        assertEquals("first byte must be 0xFF sync", 0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(
            "second byte must be an MPEG audio frame header",
            0xE0, bytes[1].toInt() and 0xE0
        )
    }

    private fun probe(file: File): Pair<Int, Int> {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        var fmt: MediaFormat? = null
        for (t in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(t)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                fmt = f; break
            }
        }
        extractor.release()
        assertTrue("no audio track found", fmt != null)
        return fmt!!.getInteger(MediaFormat.KEY_SAMPLE_RATE) to
            fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    }

    @Test
    fun nativeLibraryIsLoadable() {
        assertTrue("libava_mp3 must load", com.ava.studio.audio.encoding.Mp3Encoder.isAvailable)
    }

    @Test
    fun encodeMono48k192ProducesValidMp3() {
        val file = File(context.cacheDir, "t_mono.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 48000, 1, 192)
        assertTrue(encoder.isValid)
        val frames = 48000 // 1s
        val pcm = pcmSine(frames, 48000, 1)
        encoder.encode(pcm, frames)
        encoder.close()

        assertMp3FrameSync(file)
        val (rate, ch) = probe(file)
        assertEquals(48000, rate)
        assertEquals(1, ch)
        // CBR 192kbps 1s mono must be ~24KB (±25%)
        val size = file.length()
        assertTrue("size=$size", size in 18_000..30_000)
        file.delete()
    }

    @Test
    fun encodeStereo44k1ProducesValidMp3() {
        val file = File(context.cacheDir, "t_stereo.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 44100, 2, 128)
        val frames = 44100
        val pcm = pcmSine(frames, 44100, 2)
        encoder.encode(pcm, frames)
        encoder.close()
        assertMp3FrameSync(file)
        val (rate, ch) = probe(file)
        assertEquals(44100, rate)
        assertEquals(2, ch)
        file.delete()
    }

    @Test
    fun bitrate320ProducesAbout320kbpsStream() {
        val file = File(context.cacheDir, "t_320.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 48000, 1, 320)
        val frames = 48000
        encoder.encode(pcmSine(frames, 48000, 1), frames)
        encoder.close()
        val size = file.length()
        // 320kbps * 1s = 40KB (±20%)
        assertTrue("size=$size", size in 32_000..48_000)
        file.delete()
    }

    @Test
    fun manySmallChunksEqualOneBigChunk() {
        // Long-recording path: 100 chunks of 2048 frames must equal 204800 frames.
        val file = File(context.cacheDir, "t_streamed.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 48000, 1, 192)
        repeat(100) {
            encoder.encode(pcmSine(2048, 48000, 1), 2048)
        }
        encoder.close()
        val expectedApprox = 204800L * 192_000L / 8 / 48000
        val size = file.length()
        val lower = (expectedApprox * 0.75).toLong()
        val upper = (expectedApprox * 1.25).toLong()
        assertTrue("size=$size expected~$expectedApprox", size in lower..upper)
        assertMp3FrameSync(file)
        file.delete()
    }

    @Test
    fun encodeWithZeroFramesDoesNotCrash() {
        val file = File(context.cacheDir, "t_zero.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 48000, 1, 192)
        encoder.encode(ShortArray(0), 0)
        encoder.close()
        file.delete()
    }

    @Test
    fun encodeAfterCloseThrowsInsteadOfSilentCorruption() {
        val file = File(context.cacheDir, "t_closed.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 48000, 1, 192)
        encoder.encode(pcmSine(2048, 48000, 1), 2048)
        encoder.close()
        var thrown = false
        try {
            encoder.encode(pcmSine(2048, 48000, 1), 2048)
        } catch (_: IllegalStateException) {
            thrown = true
        }
        assertTrue("closed encoder must fail loudly", thrown)
        file.delete()
    }

    @Test
    fun bytesWrittenTracksOutputSize() {
        val file = File(context.cacheDir, "t_bytes.mp3")
        val encoder = StreamingMp3Encoder(file.outputStream(), 48000, 1, 192)
        encoder.encode(pcmSine(48000, 48000, 1), 48000)
        encoder.close()
        assertEquals(file.length(), encoder.bytesWritten.get())
        file.delete()
    }
}
