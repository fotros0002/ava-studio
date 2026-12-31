package com.ava.studio.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ava.studio.data.db.AvaDatabase
import com.ava.studio.data.repository.RecordingRepositoryImpl
import com.ava.studio.data.repository.TranscriptRepositoryImpl
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.Transcript
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Acceptance scenario I of Issue #7: closing and reopening the app must keep
 * the recording, its audio file, the transcript, their stable link and the
 * user's edited text. This test writes through the production repositories,
 * CLOSES the database, reopens a fresh instance (the same builder the app
 * uses, including the production migration) and verifies everything again.
 */
@RunWith(AndroidJUnit4::class)
class PersistenceRestartInstrumentedTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dbName = "ava_persist_test.db"

    private fun newDb(): AvaDatabase =
        Room.databaseBuilder(context, AvaDatabase::class.java, dbName)
            .addMigrations(AvaDatabase.MIGRATION_1_2)
            .build()

    @Test
    fun a_recordingTranscriptLinkAndAudioSurviveReopen(): Unit = runBlocking {
        context.deleteDatabase(dbName)

        // A real audio file on disk (the archive stores files separately from Room).
        val audio = File(context.filesDir, "persist_${System.currentTimeMillis()}.wav")
        audio.outputStream().use { out ->
            out.write(ByteArray(96_000))
        }

        val now = System.currentTimeMillis()
        val recording = Recording(
            id = "persist-rec-1",
            title = "ضبط ماندگار",
            filePath = audio.absolutePath,
            durationMs = 9_600,
            fileSize = audio.length(),
            mimeType = "audio/wav",
            format = AudioFormat.WAV,
            createdAt = now,
            updatedAt = now,
            bitrate = 0,
            sampleRate = 48_000,
            sourceType = SourceType.RECORDED,
            peaks = listOf(0.3f, 0.6f, 0.2f, 0.5f)
        )
        val transcript = Transcript(
            id = "persist-tr-1",
            title = recording.title,
            recordingId = recording.id,
            audioPath = recording.filePath,
            audioDurationMs = recording.durationMs,
            audioSizeBytes = recording.fileSize,
            language = "fa",
            engine = "TinyASR",
            engineVersion = "39021c5",
            rawText = "این متن خام موتور است و تغییرناپذیر",
            editedText = "این متن ویرایش‌شدهٔ کاربر است",
            segments = emptyList(),
            createdAt = now,
            updatedAt = now
        )

        // Session 1: write + close.
        val db1 = newDb()
        RecordingRepositoryImpl(db1.dao()).insert(recording)
        TranscriptRepositoryImpl(db1.dao()).insert(transcript)
        RecordingRepositoryImpl(db1.dao()).addBookmark(
            Bookmark(id = "persist-bm-1", recordingId = recording.id, title = "نشانک", timeMs = 1_200)
        )
        db1.close()

        // Session 2 (the "restart"): fresh DB instance + fresh repositories.
        val db2 = newDb()
        val recordings = RecordingRepositoryImpl(db2.dao())
        val transcripts = TranscriptRepositoryImpl(db2.dao())

        val recAgain = recordings.getRecording(recording.id)
        assertNotNull("recording disappeared after reopen", recAgain)
        assertEquals("ضبط ماندگار", recAgain!!.title)
        assertEquals(recording.filePath, recAgain.filePath)
        assertEquals(recording.peaks, recAgain.peaks)
        assertEquals(recording.durationMs, recAgain.durationMs)
        assertTrue("audio file itself is gone", File(recAgain.filePath).exists())

        val trAgain = transcripts.latestForRecording(recording.id)
        assertNotNull("transcript link lost after reopen", trAgain)
        assertEquals(recording.id, trAgain!!.recordingId)
        assertEquals("این متن خام موتور است و تغییرناپذیر", trAgain.rawText)
        assertEquals("این متن ویرایش‌شدهٔ کاربر است", trAgain.editedText)

        val marks = recordings.bookmarksOf(recording.id)
        assertEquals(1, marks.size)
        assertEquals(1_200L, marks[0].timeMs)

        assertEquals(1, transcripts.count())

        db2.close()
        context.deleteDatabase(dbName)
    }
}
