package com.ava.studio.acceptance

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.data.db.AvaDatabase
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.data.repository.RecordingRepositoryImpl
import com.ava.studio.data.repository.TranscriptRepositoryImpl
import com.ava.studio.audio.editor.EditorEngine
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.usecase.DeleteRecordingsUseCase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Acceptance T01–T03 + T04 (decode path) + T18 (corrupt file) on the real
 * production code — repositories, use case, decoder and editor engine; no
 * mocks. The core invariant under test: deleting audio/text/case must leave
 * NO orphaned rows or files behind, and each deletion is independently scoped.
 */
@RunWith(AndroidJUnit4::class)
class DeleteArchiveAcceptanceTest {

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dbName = "ava_delete_test.db"

    private fun newDeps(): Triple<AvaDatabase, RecordingRepositoryImpl, TranscriptRepositoryImpl> {
        val db = Room.inMemoryDatabaseBuilder(context, AvaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return Triple(db, RecordingRepositoryImpl(db.dao()), TranscriptRepositoryImpl(db.dao()))
    }

    private fun makeRecording(id: String, fileName: String): Pair<Recording, File> {
        val audio = File(context.filesDir, fileName)
        audio.outputStream().use { out -> out.write(ByteArray(120_000) { (it * 7).toByte() }) }
        val now = System.currentTimeMillis()
        val rec = Recording(
            id = id,
            title = "پروندهٔ آزمون حذف",
            filePath = audio.absolutePath,
            durationMs = 4_000,
            fileSize = audio.length(),
            mimeType = "audio/wav",
            format = AudioFormat.WAV,
            createdAt = now,
            updatedAt = now,
            bitrate = 0,
            sampleRate = 48_000,
            sourceType = SourceType.RECORDED,
            peaks = listOf(0.2f, 0.4f)
        )
        return Pair(rec, audio)
    }

    private fun makeTranscript(id: String, rec: Recording): Transcript = Transcript(
        id = id,
        title = rec.title,
        recordingId = rec.id,
        audioPath = rec.filePath,
        audioDurationMs = rec.durationMs,
        audioSizeBytes = rec.fileSize,
        language = "fa",
        engine = "TinyASR",
        engineVersion = "39021c5",
        rawText = "متن آزمون حذف",
        editedText = "",
        segments = emptyList(),
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis()
    )

    /** T01+T03: deleting a recording removes its audio file AND its linked transcript — no orphans. */
    @Test
    fun t01_t03_deleteCaseRemovesAudioFileAndLinkedTranscript(): Unit = runBlocking {
        val (db, recRepo, trRepo) = newDeps()
        val (rec, audio) = makeRecording("del-rec-1", "del_case_1.wav")
        recRepo.insert(rec)
        trRepo.insert(makeTranscript("del-tr-1", rec))
        val useCase = DeleteRecordingsUseCase(recRepo, trRepo)

        useCase(listOf(rec.id))

        assertNull("recording row must be gone", recRepo.getRecording(rec.id))
        val linked = trRepo.idsForRecording(rec.id)
        assertTrue("linked transcript must be gone (no orphan row)", linked.isEmpty())
        assertTrue("transcript row must be deleted", trRepo.getTranscript("del-tr-1") == null)
        assertFalse("audio file must be deleted from disk", audio.exists())
        db.close()
    }

    /** T02: deleting a transcript NEVER touches the audio file or the recording. */
    @Test
    fun t02_deleteTranscriptKeepsRecordingAndAudio(): Unit = runBlocking {
        val (db, recRepo, trRepo) = newDeps()
        val (rec, audio) = makeRecording("del-rec-2", "del_case_2.wav")
        recRepo.insert(rec)
        trRepo.insert(makeTranscript("del-tr-2", rec))

        trRepo.deleteAll(listOf("del-tr-2"))

        assertTrue("transcript must be deleted", trRepo.getTranscript("del-tr-2") == null)
        assertNotNull("recording must survive transcript deletion", recRepo.getRecording(rec.id))
        assertTrue("audio file must survive transcript deletion", audio.exists())
        db.close()
        audio.delete()
    }

    /** T04 (decode path): the editor opens a real WAV without crashing, with real peaks. */
    @Test
    fun t04_editorOpensRealWavWithoutCrash(): Unit = runBlocking {
        val pcm = synthesizedPcmBytes(seconds = 2)
        val wav = wavFile("editor_open.wav", pcm, sampleRate = 16_000, channels = 1)
        val decoder = AudioDecoder(context)
        val decoded = decoder.decode(wav.absolutePath)
        assertTrue(
            "streamed WAV decode duration (${decoded.durationMs}ms)",
            Math.abs(decoded.durationMs - 2_000L) <= 120L
        )
        assertEquals(1, decoded.channels)
        assertTrue("peaks must be real", decoded.peaks.isNotEmpty())

        val engine = EditorEngine(context, decoder, AudioFileManager(context))
        val rec = Recording(
            id = "editor-rec",
            title = "ویرایش آزمون",
            filePath = wav.absolutePath,
            durationMs = decoded.durationMs,
            fileSize = wav.length(),
            mimeType = "audio/wav",
            format = AudioFormat.WAV,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            bitrate = 0,
            sampleRate = decoded.sampleRate,
            sourceType = SourceType.IMPORTED,
            peaks = decoded.peaks
        )
        val data = engine.open(rec, emptyList())
        assertNotNull("editor must open the real file without crashing", data)
        assertTrue("editor waveform must be real", data!!.peaks.isNotEmpty())
        engine.close()
        wav.delete()
    }

    /** T18: a corrupt audio file must fail with an exception, never crash the process. */
    @Test
    fun t18_corruptAudioFailsCleanlyWithoutCrash(): Unit = runBlocking {
        val corrupt = File(context.filesDir, "corrupt_acceptance.mp3")
        corrupt.outputStream().use { out ->
            out.write(ByteArray(8_192) { (it % 251).toByte() })
        }
        val decoder = AudioDecoder(context)
        var failed = false
        try {
            decoder.decodeForTranscription(corrupt.absolutePath)
        } catch (expected: Throwable) {
            failed = true
        }
        assertTrue("decoder must reject a corrupt file with a catchable error", failed)
        corrupt.delete()
    }

    // ---- helpers ----

    private fun synthesizedPcmBytes(seconds: Int, sampleRate: Int = 16_000): ByteArray {
        val frames = seconds * sampleRate
        val out = ByteArray(frames * 2)
        for (i in 0 until frames) {
            val v = (Math.sin(2.0 * Math.PI * 220.0 * i / sampleRate) * 8_000).toInt()
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun wavFile(name: String, pcm: ByteArray, sampleRate: Int, channels: Int): File {
        val f = File(context.filesDir, name)
        java.io.RandomAccessFile(f, "rw").use { raf ->
            val header = ByteArray(44)
            fun putInt(off: Int, v: Int) {
                header[off] = (v and 0xFF).toByte()
                header[off + 1] = ((v shr 8) and 0xFF).toByte()
                header[off + 2] = ((v shr 16) and 0xFF).toByte()
                header[off + 3] = ((v shr 24) and 0xFF).toByte()
            }
            fun putShort(off: Int, v: Int) {
                header[off] = (v and 0xFF).toByte()
                header[off + 1] = ((v shr 8) and 0xFF).toByte()
            }
            val dataLen = pcm.size
            putInt(0, 0x46464952) // "RIFF" as little-endian bytes
            putInt(4, 36 + dataLen)
            putInt(8, 0x45564157) // "WAVE"
            putInt(12, 0x20746D66) // "fmt "
            putInt(16, 16)
            putShort(20, 1) // PCM
            putShort(22, channels)
            putInt(24, sampleRate)
            putInt(28, sampleRate * channels * 2)
            putShort(32, (channels * 2))
            putShort(34, 16)
            putInt(36, 0x61746164) // "data"
            putInt(40, dataLen)
            raf.write(header)
            raf.write(pcm)
        }
        return f
    }
}
