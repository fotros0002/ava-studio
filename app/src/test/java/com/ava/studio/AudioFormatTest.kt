package com.ava.studio

import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.BitrateOption
import com.ava.studio.domain.model.SampleRateOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Format/bitrate/sample-rate option contracts. */
class AudioFormatTest {

    @Test
    fun `fromExtension is case-insensitive`() {
        assertEquals(AudioFormat.MP3, AudioFormat.fromExtension("mp3"))
        assertEquals(AudioFormat.MP3, AudioFormat.fromExtension("MP3"))
        assertEquals(AudioFormat.WAV, AudioFormat.fromExtension("Wav"))
        assertEquals(AudioFormat.M4A, AudioFormat.fromExtension("m4a"))
    }

    @Test
    fun `fromExtension rejects unknown and empty`() {
        assertNull(AudioFormat.fromExtension("flac"))
        assertNull(AudioFormat.fromExtension(""))
        assertNull(AudioFormat.fromExtension(null))
    }

    @Test
    fun `mime types are real audio containers`() {
        assertEquals("audio/mpeg", AudioFormat.MP3.mimeType)
        assertEquals("audio/wav", AudioFormat.WAV.mimeType)
        assertEquals("audio/mp4", AudioFormat.M4A.mimeType)
    }

    @Test
    fun `defaults are the documented ones`() {
        assertEquals(192, BitrateOption.DEFAULT.kbps)
        assertEquals(48000, SampleRateOption.DEFAULT.hz)
        assertEquals(AudioFormat.MP3, AudioFormat.entries[0])
    }

    @Test
    fun `bitrate options cover 128 192 320`() {
        assertEquals(listOf(128, 192, 320), BitrateOption.entries.map { it.kbps })
    }
}
