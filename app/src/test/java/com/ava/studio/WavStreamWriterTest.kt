package com.ava.studio

import com.ava.studio.audio.encoding.WavStreamWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/**
 * Verifies that WavStreamWriter emits a real RIFF/WAVE structure and that
 * close() finalizes the header AND releases the file stream (QA fix: the
 * FileOutputStream used to leak on every recording).
 */
class WavStreamWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun pcm(block: Int) = ShortArray(block) { i ->
        ((i % 64) * 256).coerceAtMost(Short.MAX_VALUE.toInt()).toShort()
    }

    @Test
    fun `writes valid RIFF header with correct sizes`() {
        val file = File(tmp.root, "a.wav")
        val sampleRate = 48000
        val channels = 1
        val writer = WavStreamWriter(file, sampleRate, channels)
        val frames = 1000
        writer.encode(pcm(frames), frames)
        writer.close()

        assertEquals(44L + frames * 2, file.length())

        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(44)
            raf.readFully(header)
            fun ascii(off: Int, len: Int) = String(header, off, len, Charsets.US_ASCII)
            fun leInt(off: Int) =
                (header[off].toInt() and 0xFF) or ((header[off + 1].toInt() and 0xFF) shl 8) or
                    ((header[off + 2].toInt() and 0xFF) shl 16) or ((header[off + 3].toInt() and 0xFF) shl 24)
            fun leShort(off: Int) =
                (header[off].toInt() and 0xFF) or ((header[off + 1].toInt() and 0xFF) shl 8)

            assertEquals("RIFF", ascii(0, 4))
            assertEquals(36 + frames * 2, leInt(4))
            assertEquals("WAVE", ascii(8, 4))
            assertEquals("fmt ", ascii(12, 4))
            assertEquals(16, leInt(16))
            assertEquals(1, leShort(20)) // PCM
            assertEquals(channels, leShort(22))
            assertEquals(sampleRate, leInt(24))
            assertEquals(sampleRate * channels * 2, leInt(28))
            assertEquals(channels * 2, leShort(32))
            assertEquals(16, leShort(34))
            assertEquals("data", ascii(36, 4))
            assertEquals(frames * 2, leInt(40))
        }
    }

    @Test
    fun `close releases the underlying stream so the file is re-openable`() {
        val file = File(tmp.root, "b.wav")
        val writer = WavStreamWriter(file, 44100, 2)
        val frames = 500
        val stereo = ShortArray(frames * 2) { i -> ((i * 7) % 32767).toShort() }
        // Shared contract: encode() counts per-channel FRAMES (engine + split
        // manager both pass frames; stereo data bytes = frames * channels * 2).
        writer.encode(stereo, frames)
        writer.close()

        // After close() the stream must be released: header patched, file intact.
        val renamed = File(tmp.root, "c.wav")
        assertTrue("file must not be locked by an open stream", file.renameTo(renamed))
        assertEquals(44L + frames * 2 * 2, renamed.length())
    }

    @Test
    fun `zero-length session still produces a valid header`() {
        val file = File(tmp.root, "d.wav")
        val writer = WavStreamWriter(file, 48000, 1)
        writer.close()
        assertEquals(44L, file.length())
        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(4)
            raf.readFully(head)
            assertEquals("RIFF", String(head, Charsets.US_ASCII))
        }
    }

    @Test
    fun `multiple encode calls accumulate`() {
        val file = File(tmp.root, "e.wav")
        val writer = WavStreamWriter(file, 48000, 1)
        repeat(5) { writer.encode(pcm(512), 512) }
        writer.close()
        assertEquals(44L + 5 * 512 * 2, file.length())
    }
}
