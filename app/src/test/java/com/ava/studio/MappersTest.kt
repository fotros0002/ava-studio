package com.ava.studio

import com.ava.studio.data.db.BookmarkEntity
import com.ava.studio.data.db.RecordingEntity
import com.ava.studio.data.db.RecordingWithBookmarks
import com.ava.studio.data.repository.Mappers
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round-trip + fallback checks for the Room <-> domain mappers.
 * Note: toDomain/toEntity are member extensions of [Mappers], so the conversion
 * calls run inside `with(Mappers) { ... }`.
 */
class MappersTest {

    private fun entity(bookmarks: List<BookmarkEntity> = emptyList()) = RecordingWithBookmarks(
        recording = RecordingEntity(
            id = "id-1",
            title = "تست ضبط",
            filePath = "/data/recordings/id-1.mp3",
            durationMs = 61_500,
            fileSize = 983_040,
            mimeType = "audio/mpeg",
            format = "mp3",
            createdAt = 1_000L,
            updatedAt = 2_000L,
            bitrate = 192,
            sampleRate = 48000,
            description = "توضیح",
            isFavorite = true,
            sourceType = "RECORDED",
            originalRecordingId = null,
            peaks = Mappers.peaksToBytes(listOf(0.1f, 0.5f, 0.9f))
        ),
        bookmarks = bookmarks
    )

    private fun bookmarkEntity(recId: String = "id-1") = BookmarkEntity(
        id = "bm-1", recordingId = recId, title = "نشانک ۱",
        timeMs = 5_000, description = "", colorArgb = 0xFF16D9E7, createdAt = 1_500L
    )

    @Test
    fun `recording entity to domain maps every field`() {
        val domain = with(Mappers) { entity().toDomain() }
        assertEquals("id-1", domain.id)
        assertEquals("تست ضبط", domain.title)
        assertEquals(61_500L, domain.durationMs)
        assertEquals(AudioFormat.MP3, domain.format)
        assertEquals(192, domain.bitrate)
        assertEquals(48000, domain.sampleRate)
        assertEquals(true, domain.isFavorite)
        assertEquals(SourceType.RECORDED, domain.sourceType)
        assertEquals(listOf(0.1f, 0.5f, 0.9f), domain.peaks)
    }

    @Test
    fun `bookmarks travel with the recording`() {
        val domain = with(Mappers) { entity(listOf(bookmarkEntity())).toDomain() }
        assertEquals(1, domain.bookmarks.size)
        assertEquals("نشانک ۱", domain.bookmarks[0].title)
        assertEquals(5_000L, domain.bookmarks[0].timeMs)
    }

    @Test
    fun `unknown sourceType falls back to RECORDED without crashing`() {
        val e = entity().recording.copy(sourceType = "GARBAGE")
        val domain = with(Mappers) { RecordingWithBookmarks(e, emptyList()).toDomain() }
        assertEquals(SourceType.RECORDED, domain.sourceType)
    }

    @Test
    fun `unknown format falls back to MP3`() {
        val e = entity().recording.copy(format = "flac")
        val domain = with(Mappers) { RecordingWithBookmarks(e, emptyList()).toDomain() }
        assertEquals(AudioFormat.MP3, domain.format)
    }

    @Test
    fun `domain to entity and back is lossless`() {
        val original = with(Mappers) { entity(listOf(bookmarkEntity())).toDomain() }
        val round = with(Mappers) {
            original.toEntity().let {
                RecordingWithBookmarks(it, listOf(bookmarkEntity())).toDomain()
            }
        }
        assertEquals(original, round.copy(bookmarks = round.bookmarks))
        assertEquals(original.id, round.id)
        assertEquals(original.peaks, round.peaks)
    }

    @Test
    fun `peaks byte encoding round-trips`() {
        val peaks = listOf(0f, 0.02f, 0.5f, 1f, 0.12345f)
        val bytes = Mappers.peaksToBytes(peaks)
        assertEquals(peaks.size * 4, bytes.size)
        assertEquals(peaks, Mappers.peaksFromBytes(bytes))
    }

    @Test
    fun `peaksFromBytes handles null empty and ragged input`() {
        assertTrue(Mappers.peaksFromBytes(null).isEmpty())
        assertTrue(Mappers.peaksFromBytes(ByteArray(0)).isEmpty())
        // 5 bytes -> only one complete float is read, no crash
        val out = Mappers.peaksFromBytes(byteArrayOf(0, 0, 0, 0, 0))
        assertEquals(1, out.size)
    }

    @Test
    fun `bookmark entity domain round trip`() {
        val (b, back) = with(Mappers) {
            val domain = bookmarkEntity().toDomain()
            domain to domain.toEntity()
        }
        assertEquals(b, Bookmark(
            id = back.id, recordingId = back.recordingId, title = back.title,
            timeMs = back.timeMs, description = back.description,
            colorArgb = back.colorArgb, createdAt = back.createdAt
        ))
    }
}
