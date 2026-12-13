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

/** End-to-end split test: WAV -> PCM -> standalone MP3 -> platform decoder. */
@RunWith(AndroidJUnit4::class)
class AudioSplitManagerInstrumentedTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun splitCreatesPlayableOrderedMp3AndPreservesOriginal() = runBlocking {
        val sampleRate = 44_100
        val frames = sampleRate
        val source = File(context.cacheDir, "split_source_\${System.currentTimeMillis()}.wav")
        val id = "split-test-\${System.currentTimeMillis()}"
        val outputDir = File(context.filesDir, "audio_splits/$id")

        try {
            val pcm = ShortArray(frames) { frame ->
                (16_000 * sin(2 * PI * 440.0 * frame / sampleRate)).toInt().toShort()
            }
            WavStreamWriter(source, sampleRate, 1).use { it.encode(pcm, pcm.size) }

            val now = System.currentTimeMillis()
            val recording = Recording(
                id = id,
                title = "جلسه طولانی",
                filePath = source.absolutePath,
                durationMs = 1_000L,
                fileSize = source.length(),
                mimeType = "audio/wav",
                format = AudioFormat.WAV,
                createdAt = now,
                updatedAt = now,
                bitrate = 0,
                sampleRate = sampleRate,
                sourceType = SourceType.RECORDED
            )
            val decoder = AudioDecoder(context)
            val manager = AudioSplitManager(context, decoder)
            val parts = manager.splitToMp3(recording, 30_000L)

            assertEquals(1, parts.size)
            assertEquals("جلسه طولانی_part01.mp3", parts.first().file.name)
            assertTrue(parts.first().file.isFile && parts.first().file.length() > 100L)
            assertTrue("source file must not be modified or removed", source.exists())

            val decoded = decoder.decode(parts.first().file.absolutePath)
            try {
                assertTrue("decoded duration=\${decoded.durationMs}", decoded.durationMs in 700L..1_500L)
                assertEquals(1, decoded.channels)
            } finally {
                decoded.pcmFile.delete()
            }
        } finally {
            source.delete()
            outputDir.deleteRecursively()
        }
    }
}
