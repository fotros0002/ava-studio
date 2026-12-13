package com.ava.studio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.encoding.WavStreamWriter
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.audio.processing.AudioSplitManager
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** End-to-end split tests: WAV -> PCM -> standalone parts -> platform decoder. */
@RunWith(AndroidJUnit4::class)
class AudioSplitManagerInstrumentedTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun makeRecording(id: String, sampleRate: Int, frames: Int, source: File) =
        Recording(
            id = id,
            title = "جلسه طولانی",
            filePath = source.absolutePath,
            durationMs = frames * 1000L / sampleRate,
            fileSize = source.length(),
            mimeType = "audio/wav",
            format = AudioFormat.WAV,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            bitrate = 0,
            sampleRate = sampleRate,
            sourceType = SourceType.RECORDED
        )

    /** 31s mono source, 30s segments -> exactly 2 parts, tail keeps the remainder. */
    @Test
    fun splitCreatesPlayableOrderedMp3AndPreservesOriginal() = runBlocking {
        splitScenario(AudioFormat.MP3, "mp3")
    }

    /**
     * Real OGG/Vorbis engine: 31s source split into two standalone OGG parts.
     * Verifies the container magic + Vorbis codec headers, decodes both parts
     * through the platform decoder, and checks the source stays intact.
     */
    @Test
    fun splitCreatesPlayableOrderedOggWithRealVorbisCodec() = runBlocking {
        splitScenario(AudioFormat.OGG, "ogg")
    }

    private suspend fun splitScenario(format: AudioFormat, ext: String) {
        val sampleRate = 44_100
        val frames = sampleRate * 31
        val source = File(context.cacheDir, "split_source_${format.name}_" + System.currentTimeMillis() + ".wav")
        val id = "split-test-${format.name}-" + System.currentTimeMillis()
        val outputDir = File(context.filesDir, "audio_splits/$id")

        try {
            val pcm = ShortArray(frames) { frame ->
                (16_000 * sin(2 * PI * 440.0 * frame / sampleRate)).toInt().toShort()
            }
            WavStreamWriter(source, sampleRate, 1).use { it.encode(pcm, pcm.size) }

            val recording = makeRecording(id, sampleRate, frames, source)
            val decoder = AudioDecoder(context)
            val manager = AudioSplitManager(context, decoder)
            val parts = manager.splitToParts(recording, 30_000L, format)

            assertEquals(2, parts.size)
            assertEquals("جلسه طولانی_part01.$ext", parts[0].file.name)
            assertEquals("جلسه طولانی_part02.$ext", parts[1].file.name)
            assertTrue(parts.all { it.file.isFile && it.file.length() > 100L })
            assertTrue("source file must not be modified or removed", source.exists())
            assertTrue("all parts must report the chosen format", parts.all { it.format == format })

            if (format == AudioFormat.OGG) {
                // Container/codec must be real OGG + Vorbis, not a renamed MP3.
                val head = parts[0].file.readBytes().copyOf(64)
                val headStr = String(head, Charsets.US_ASCII)
                assertTrue("container must start with OggS magic", headStr.startsWith("OggS"))
                assertTrue(
                    "Vorbis identification header must be present",
                    headStr.contains("\u0001vorbis")
                )
            }

            val firstDecoded = decoder.decode(parts[0].file.absolutePath)
            val secondDecoded = decoder.decode(parts[1].file.absolutePath)
            try {
                assertTrue("first duration=" + firstDecoded.durationMs, firstDecoded.durationMs in 29_000L..31_500L)
                assertTrue("last duration=" + secondDecoded.durationMs, secondDecoded.durationMs in 700L..1_500L)
                assertEquals(1, firstDecoded.channels)
                assertEquals(1, secondDecoded.channels)
                // Part durations must sum to ~ the source duration (encoder delay tolerance).
                val sum = firstDecoded.durationMs + secondDecoded.durationMs
                assertTrue("sum=$sum must cover source 31s within tolerance", sum in 30_000L..32_500L)
            } finally {
                firstDecoded.pcmFile.delete()
                secondDecoded.pcmFile.delete()
            }
        } finally {
            source.delete()
            outputDir.deleteRecursively()
        }
    }
}
