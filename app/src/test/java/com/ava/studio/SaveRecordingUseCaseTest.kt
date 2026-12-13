package com.ava.studio

import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.BookmarkMark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.StoppedRecording
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.usecase.SaveRecordingUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regression tests for the two P0 storage bugs found in QA (2026-12-12):
 * 1. Bookmarks were inserted before the recording row -> FOREIGN KEY crash.
 * 2. Recordings were archived under cacheDir instead of filesDir (OS could wipe them
 *    and FileProvider sharing crashed).
 */
class SaveRecordingUseCaseTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var archiveDir: File
    private lateinit var repo: FakeRepository
    private lateinit var useCase: SaveRecordingUseCase

    private class FakeRepository : RecordingRepository {
        val recordings = MutableStateFlow<List<Recording>>(emptyList())
        val bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
        /** Records the order of write operations (regression guard for FK order). */
        val callOrder = mutableListOf<String>()

        override fun observeRecordings(): Flow<List<Recording>> = recordings
        override suspend fun getRecording(id: String): Recording? =
            recordings.value.firstOrNull { it.id == id }
        override suspend fun insert(recording: Recording) {
            callOrder += "insert:${recording.id}"
            recordings.value = recordings.value + recording
        }
        override suspend fun update(recording: Recording) {
            callOrder += "update:${recording.id}"
            recordings.value = recordings.value.map { if (it.id == recording.id) recording else it }
        }
        override suspend fun deleteAll(ids: List<String>) {
            callOrder += "delete:${ids.sorted().joinToString()}"
            recordings.value = recordings.value.filterNot { it.id in ids }
            bookmarks.value = bookmarks.value.filterNot { it.recordingId in ids }
        }
        override suspend fun rename(id: String, title: String) {
            callOrder += "rename:$id"
            recordings.value = recordings.value.map {
                if (it.id == id) it.copy(title = title) else it
            }
        }
        override suspend fun updateDescription(id: String, description: String) {
            recordings.value = recordings.value.map {
                if (it.id == id) it.copy(description = description) else it
            }
        }
        override suspend fun setFavorite(id: String, favorite: Boolean) {
            recordings.value = recordings.value.map {
                if (it.id == id) it.copy(isFavorite = favorite) else it
            }
        }
        override fun observeBookmarks(recordingId: String): Flow<List<Bookmark>> =
            bookmarks.map { list -> list.filter { it.recordingId == recordingId } }
        override suspend fun addBookmark(bookmark: Bookmark) {
            callOrder += "bookmark:${bookmark.recordingId}"
            bookmarks.value = bookmarks.value + bookmark
        }
        override suspend fun updateBookmark(bookmark: Bookmark) {
            bookmarks.value = bookmarks.value.map { if (it.id == bookmark.id) bookmark else it }
        }
        override suspend fun deleteBookmark(bookmarkId: String) {
            bookmarks.value = bookmarks.value.filterNot { it.id == bookmarkId }
        }
        override suspend fun bookmarksOf(recordingId: String): List<Bookmark> =
            bookmarks.value.filter { it.recordingId == recordingId }
    }

    @Before
    fun setup() {
        archiveDir = tmp.newFolder("recordings")
        repo = FakeRepository()
        useCase = SaveRecordingUseCase(repo, archiveDir)
    }

    private fun stopped(temp: File) = StoppedRecording(
        tempPath = temp.absolutePath,
        suggestedTitle = "AVA_MP3_2026",
        durationMs = 12_345,
        fileSize = temp.length(),
        format = AudioFormat.MP3,
        bitrateKbps = 192,
        sampleRateHz = 48000,
        peaks = listOf(0.1f, 0.2f),
        bookmarks = listOf(BookmarkMark(timeMs = 1_000, title = "نشانک ۱"))
    )

    @Test
    fun `recording is inserted BEFORE its bookmarks - regression FK order`() = runBlocking {
        val temp = tmp.newFile("tmp_1.mp3").apply { writeBytes(ByteArray(128) { 0x55 }) }
        useCase(stopped(temp), title = "عنوان")

        val insertIndex = repo.callOrder.indexOfFirst { it.startsWith("insert:") }
        val bookmarkIndex = repo.callOrder.indexOfFirst { it.startsWith("bookmark:") }
        assertTrue("insert must happen", insertIndex >= 0)
        assertTrue("bookmark must happen", bookmarkIndex >= 0)
        assertTrue(
            "recording row must be inserted before bookmarks (FK constraint)",
            insertIndex < bookmarkIndex
        )
    }

    @Test
    fun `saved file lands inside the injected archive dir - regression cache path`() = runBlocking {
        val temp = tmp.newFile("tmp_2.mp3").apply { writeBytes(ByteArray(64) { 0x11 }) }
        val rec = useCase(stopped(temp), title = "فایل")

        assertTrue(rec.filePath.startsWith(archiveDir.absolutePath))
        assertTrue(File(rec.filePath).exists())
        assertFalse("temp file must be moved, not copied+kept", temp.exists())
        assertEquals(64L, File(rec.filePath).length())
    }

    @Test
    fun `bookmarks reference the new recording id`() = runBlocking {
        val temp = tmp.newFile("tmp_3.mp3").apply { writeBytes(ByteArray(16)) }
        val rec = useCase(stopped(temp), title = "فایل")
        val saved = repo.bookmarks.value
        assertEquals(1, saved.size)
        assertEquals(rec.id, saved[0].recordingId)
        assertEquals(1_000L, saved[0].timeMs)
    }

    @Test
    fun `blank title falls back to the suggested one`() = runBlocking {
        val temp = tmp.newFile("tmp_4.mp3").apply { writeBytes(ByteArray(16)) }
        val rec = useCase(stopped(temp), title = "")
        assertTrue(
            "title=${rec.title}",
            rec.title.startsWith("AVA_MP3_") && rec.title.length > "AVA_MP3_".length
        )
    }

    @Test
    fun `wav format saves with correct extension and intact content`() = runBlocking {
        val tempDir = tmp.newFolder("otherfs")
        val temp = File(tempDir, "tmp_5.wav").apply { writeBytes(ByteArray(32) { 0x22 }) }
        val rec = useCase(
            stopped(temp).copy(format = AudioFormat.WAV),
            title = "ویو"
        )
        assertEquals("wav", File(rec.filePath).extension)
        assertTrue(File(rec.filePath).length() == 32L)
        assertFalse(temp.exists())
    }

    @Test
    fun `edited source keeps sourceType and origin`() = runBlocking {
        val temp = tmp.newFile("tmp_6.mp3").apply { writeBytes(ByteArray(16)) }
        val rec = useCase(
            stopped(temp), title = "نسخه جدید",
            sourceType = SourceType.EDITED, originalRecordingId = "origin-9"
        )
        assertEquals(SourceType.EDITED, rec.sourceType)
        assertEquals("origin-9", rec.originalRecordingId)
    }
}
