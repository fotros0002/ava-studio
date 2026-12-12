package com.ava.studio

import com.ava.studio.audio.encoding.WavStreamWriter
import com.ava.studio.audio.processing.AudioDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regression coverage for the streamed WAV header parser.
 * The first CI run of the instrumented WAV round-trip caught a real defect
 * here (the parser double-skipped after reading fmt and landed past the data
 * chunk -> "Invalid WAV file: no data chunk"). parseWavHeader is now pure JVM
 * and tested against real WavStreamWriter output.
 */
class WavHeaderParserTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeWav(file: File, sampleRate: Int, channels: Int, frames: Int) {
        val writer = WavStreamWriter(file, sampleRate, channels)
        val pcm = ShortArray(frames * channels) { ((it * 11) % 32767).toShort() }
        writer.encode(pcm, pcm.size)
        writer.close()
    }

    @Test
    fun `mono 48k wav header parses to exact chunk locations`() {
        val file = File(tmp.root, "mono.wav")
        val frames = 960
        writeWav(file, 48000, 1, frames)
        val h = AudioDecoder.parseWavHeader(file)
        assertEquals(1, h.channels)
        assertEquals(48000, h.sampleRateHz)
        assertEquals(16, h.bitsPerSample)
        // data chunk: header at 36 (after RIFF12 + fmt 8+16), payload at 44
        assertEquals(44L, h.dataOffset)
        assertEquals(frames * 2L, h.dataLength)
        assertEquals(44L + frames * 2L, file.length())
    }

    @Test
    fun `stereo 44k1 wav header parses`() {
        val file = File(tmp.root, "stereo.wav")
        val frames = 500
        writeWav(file, 44100, 2, frames)
        val h = AudioDecoder.parseWavHeader(file)
        assertEquals(2, h.channels)
        assertEquals(44100, h.sampleRateHz)
        assertEquals(frames * 2L * 2L, h.dataLength)
    }

    @Test
    fun `zero-length data chunk still locates data`() {
        val file = File(tmp.root, "empty.wav")
        WavStreamWriter(file, 48000, 1).close()
        val h = AudioDecoder.parseWavHeader(file)
        assertEquals(44L, h.dataOffset)
        // chunkSize==0 -> parser falls back to "rest of file"
        assertEquals(file.length() - 44L, h.dataLength)
    }

    @Test
    fun `non-wav file raises a clean error`() {
        val file = File(tmp.root, "bad.wav")
        file.writeBytes("NOTAWAVEFILE----".toByteArray())
        var raised = false
        try {
            AudioDecoder.parseWavHeader(file)
        } catch (_: IllegalArgumentException) {
            raised = true
        }
        assertTrue(raised)
    }

    @Test
    fun `truncated file without data chunk raises clean error`() {
        val file = File(tmp.root, "nodata.wav")
        // RIFF+WAVE header only, no chunks at all
        file.writeBytes("RIFF\u0004\u0000\u0000\u0000WAVE".toByteArray())
        var raised = false
        try {
            AudioDecoder.parseWavHeader(file)
        } catch (_: IllegalArgumentException) {
            raised = true
        }
        assertTrue(raised)
    }
}
