package com.ava.studio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ava.studio.data.db.AvaDatabase
import com.ava.studio.data.db.BookmarkEntity
import com.ava.studio.data.db.RecordingEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real Room database checks (in-memory instance on the emulator):
 * CRUD, the FK contract used by SaveRecordingUseCase, and CASCADE deletion.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseCrudInstrumentedTest {

    private lateinit var db: AvaDatabase

    private fun recording(id: String) = RecordingEntity(
        id = id, title = "t-$id", filePath = "/x/$id.mp3", durationMs = 1000,
        fileSize = 100, mimeType = "audio/mpeg", format = "mp3",
        createdAt = 100L, updatedAt = 100L, bitrate = 192, sampleRate = 48000,
        description = "", isFavorite = false, sourceType = "RECORDED",
        originalRecordingId = null, peaks = ByteArray(0)
    )

    private fun bookmark(id: String, recId: String) = BookmarkEntity(
        id = id, recordingId = recId, title = "bm", timeMs = 10,
        description = "", colorArgb = 1, createdAt = 1
    )

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AvaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun insertReadUpdateDeleteRoundTrip() = runBlocking {
        val dao = db.dao()
        dao.upsertRecording(recording("r1"))
        assertEquals(1, dao.countRecordings())
        val loaded = dao.getWithBookmarks("r1")
        assertTrue(loaded != null && loaded.recording.title == "t-r1")

        dao.rename("r1", "نام جدید", 999L)
        val renamed = dao.getWithBookmarks("r1")
        assertTrue(renamed?.recording?.title == "نام جدید")
        assertEquals(999L, renamed?.recording?.updatedAt)

        dao.deleteRecordings(listOf("r1"))
        assertEquals(0, dao.countRecordings())
        assertNull(dao.getWithBookmarks("r1"))
    }

    @Test
    fun bookmarkAddedAfterRecordingIsVisibleViaRelation() = runBlocking {
        val dao = db.dao()
        dao.upsertRecording(recording("r2"))
        dao.upsertBookmark(bookmark("b1", "r2"))
        val with = dao.getWithBookmarks("r2")
        assertEquals(1, with?.bookmarks?.size)
        assertEquals("b1", with?.bookmarks?.first()?.id)
    }

    @Test
    fun bookmarkWithoutRecordingViolatesForeignKey(): Unit = runBlocking {
        val dao = db.dao()
        var violation: Exception? = null
        try {
            dao.upsertBookmark(bookmark("b2", "missing-recording"))
        } catch (e: Exception) {
            violation = e
        }
        // The FK contract that SaveRecordingUseCase must respect (insert parent first).
        assertTrue("expected FK violation", violation != null)
    }

    @Test
    fun deletingRecordingCascadesBookmarks() = runBlocking {
        val dao = db.dao()
        dao.upsertRecording(recording("r3"))
        dao.upsertBookmark(bookmark("b3", "r3"))
        dao.upsertBookmark(bookmark("b4", "r3"))
        dao.deleteRecordings(listOf("r3"))
        assertEquals(0, dao.bookmarksOf("r3").size)
    }

    @Test
    fun multipleRecordingsWithFilterOrder() = runBlocking {
        val dao = db.dao()
        dao.upsertRecording(recording("old").copy(createdAt = 10L))
        dao.upsertRecording(recording("new").copy(createdAt = 20L))
        val all = dao.observeAllWithBookmarks().first()
        // ORDER BY createdAt DESC
        assertEquals("new", all.first().recording.id)
    }
}
