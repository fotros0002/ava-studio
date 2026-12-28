package com.ava.studio.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Regression tests for the AudioFormat extension mapping (Voice.zip OGA support). */
class AudioFormatTest {

    @Test
    fun `oga opus and ogg extensions map to OGG`() {
        assertEquals(AudioFormat.OGG, AudioFormat.fromExtension("oga"))
        assertEquals(AudioFormat.OGG, AudioFormat.fromExtension("OGA"))
        assertEquals(AudioFormat.OGG, AudioFormat.fromExtension("opus"))
        assertEquals(AudioFormat.OGG, AudioFormat.fromExtension("ogg"))
    }

    @Test
    fun `basic formats still map`() {
        assertEquals(AudioFormat.MP3, AudioFormat.fromExtension("mp3"))
        assertEquals(AudioFormat.WAV, AudioFormat.fromExtension("WAV"))
        assertEquals(AudioFormat.M4A, AudioFormat.fromExtension("m4a"))
    }

    @Test
    fun `unknown and null return null`() {
        assertNull(AudioFormat.fromExtension("xyz"))
        assertNull(AudioFormat.fromExtension(null))
    }

    @Test
    fun `mime types are the standard ones`() {
        assertEquals("audio/mpeg", AudioFormat.MP3.mimeType)
        assertEquals("audio/ogg", AudioFormat.OGG.mimeType)
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            TranscriptExportFormat.DOCX.mimeType)
    }
}
