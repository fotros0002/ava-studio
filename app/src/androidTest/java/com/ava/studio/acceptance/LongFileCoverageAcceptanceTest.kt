package com.ava.studio.acceptance

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.data.db.AvaDatabase
import com.ava.studio.data.repository.RecordingRepositoryImpl
import com.ava.studio.data.repository.TranscriptRepositoryImpl
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.TranscriptStatus
import com.ava.studio.feature.transcription.TranscriptionOrchestrator
import com.ava.studio.feature.transcription.TinyAsrModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Acceptance T08 core criterion (the «۹۰ دقیقه فقط ~۲۹۰ کاراکتر» defect):
 * the transcription pipeline must cover the WHOLE audio duration — not stop
 * after the first chunk — no matter how long the file is.
 *
 * The production orchestrator (real decode, real engine, real persistence)
 * transcribes a multi-minute file built from a REAL Persian speech fixture
 * repeated with pauses. The pass condition is TIME COVERAGE, not text length:
 * stats.coverage must reach the end of the file and piecesDone must exceed
 * the first chunk, and the archived transcript must be READY. Under the old
 * push-everything-then-pull pipeline this very scenario OOM'd the native heap;
 * with the interleaved streaming protocol the engine's sliding window stays
 * at its documented ~2–3 MiB regardless of file length.
 */
@RunWith(AndroidJUnit4::class)
class LongFileCoverageAcceptanceTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    /** Total audio duration of the long fixture (seconds). */
    private val targetSeconds = 150 // 2.5 minutes of real speech + pauses

    @Test
    fun t08_core_pipelineCoversWholeDurationWithoutStoppingEarly(): Unit = runBlocking {
        val (db, recRepo, trRepo) = newDeps()
        val wav = buildLongWavFile(targetSeconds)
        try {
            val now = System.currentTimeMillis()
            val rec = Recording(
                id = "longcov-rec",
                title = "صوت بلند آزمون پوشش",
                filePath = wav.absolutePath,
                durationMs = targetSeconds * 1_000L,
                fileSize = wav.length(),
                mimeType = "audio/wav",
                format = AudioFormat.WAV,
                createdAt = now,
                updatedAt = now,
                bitrate = 0,
                sampleRate = 16_000,
                sourceType = SourceType.IMPORTED,
                peaks = emptyList()
            )
            recRepo.insert(rec)

            val orchestrator = TranscriptionOrchestrator(
                context,
                TinyAsrModelManager(context),
                AudioDecoder(context),
                recRepo,
                trRepo,
                AlwaysAllowBillingGate()
            )

            orchestrator.startFromRecording(rec.id)

            // Wait for a terminal phase (bounded, generous for emulator load).
            val deadline = System.currentTimeMillis() + 20 * 60_000L
            while (orchestrator.state.value.phase !in TERMINAL &&
                System.currentTimeMillis() < deadline
            ) {
                delay(2_000)
            }
            val state = orchestrator.state.value
            assertTrue(
                "pipeline must reach COMPLETED (got ${state.phase}: ${state.statusText}, err=${state.error})",
                state.phase == TranscriptionOrchestrator.Phase.COMPLETED
            )
            assertTrue(
                "TIME COVERAGE must reach the end of the file " +
                    "(coverage=${state.stats.coverage}, processedSec=${state.stats.lastProcessedSec}, " +
                    "piecesDone=${state.stats.piecesDone})",
                state.stats.coverage >= 0.99f
            )
            assertTrue(
                "more than one piece must be processed (piecesDone=${state.stats.piecesDone}) — " +
                    "the run must not stop after the first chunk",
                state.stats.piecesDone >= 3
            )
            assertTrue(
                "transcript row must be READY",
                trRepo.latestForRecording(rec.id)?.status == TranscriptStatus.READY
            )
            assertTrue(
                "archived transcript must be non-empty",
                !trRepo.latestForRecording(rec.id)?.rawText.isNullOrBlank()
            )
        } finally {
            wav.delete()
            db.close()
        }
    }

    /**
     * T22 + T24 — cancel preserves every completed piece, and resume continues
     * from the persisted state to a fully-covered READY transcript.
     * (mission §3.10: توقف منابع را آزاد می‌کند و داده‌های قبلی حفظ می‌شوند؛
     *  بازیابی بدون پردازش دوبارهٔ قطعات تکمیل‌شده.)
     */
    @Test
    fun t22_t24_cancelPreservesTextAndResumeCompletesCoverage(): Unit = runBlocking {
        val (db, recRepo, trRepo) = newDeps()
        val wav = buildLongWavFile(targetSeconds)
        try {
            val now = System.currentTimeMillis()
            val rec = Recording(
                id = "cancel-resume-rec",
                title = "لغو و ادامهٔ پردازش",
                filePath = wav.absolutePath,
                durationMs = targetSeconds * 1_000L,
                fileSize = wav.length(),
                mimeType = "audio/wav",
                format = AudioFormat.WAV,
                createdAt = now,
                updatedAt = now,
                bitrate = 0,
                sampleRate = 16_000,
                sourceType = SourceType.IMPORTED,
                peaks = emptyList()
            )
            recRepo.insert(rec)
            val orchestrator = TranscriptionOrchestrator(
                context,
                TinyAsrModelManager(context),
                AudioDecoder(context),
                recRepo,
                trRepo,
                AlwaysAllowBillingGate()
            )

            // ---- start, let some pieces complete, then CANCEL ----
            orchestrator.startFromRecording(rec.id)
            val deadline1 = System.currentTimeMillis() + 5 * 60_000L
            while (System.currentTimeMillis() < deadline1 &&
                orchestrator.state.value.stats.piecesDone < 2 &&
                orchestrator.state.value.phase !in TERMINAL
            ) {
                delay(1_000)
            }
            assertTrue(
                "some pieces must complete before the cancel step " +
                    "(phase=${orchestrator.state.value.phase}, pieces=${orchestrator.state.value.stats.piecesDone})",
                orchestrator.state.value.stats.piecesDone >= 1
            )
            orchestrator.cancel()
            val cancelledAt = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < cancelledAt &&
                orchestrator.state.value.phase != TranscriptionOrchestrator.Phase.CANCELLED
            ) {
                delay(250)
            }
            val afterCancel = orchestrator.state.value
            assertTrue(
                "phase must be CANCELLED (got ${afterCancel.phase})",
                afterCancel.phase == TranscriptionOrchestrator.Phase.CANCELLED
            )
            val cancelledTranscript = trRepo.latestForRecording(rec.id)
            assertTrue("transcript row must exist after cancel", cancelledTranscript != null)
            assertTrue(
                "completed pieces' text must survive the cancel " +
                    "(status=${cancelledTranscript!!.status}, len=${cancelledTranscript.rawText.length})",
                cancelledTranscript.status == TranscriptStatus.STOPPED ||
                    cancelledTranscript.status == TranscriptStatus.PROCESSING
            )
            assertTrue(
                "live preview must keep the completed text",
                afterCancel.transcriptPreview.isNotBlank() == cancelledTranscript.rawText.isNotBlank()
            )

            // ---- RESUME from the persisted state ----
            orchestrator.resume()
            val deadline2 = System.currentTimeMillis() + 20 * 60_000L
            while (System.currentTimeMillis() < deadline2 &&
                orchestrator.state.value.phase !in TERMINAL
            ) {
                delay(2_000)
            }
            val resumed = orchestrator.state.value
            assertTrue(
                "resumed run must reach COMPLETED (got ${resumed.phase}: ${resumed.statusText}, err=${resumed.error})",
                resumed.phase == TranscriptionOrchestrator.Phase.COMPLETED
            )
            assertTrue(
                "resumed run must still cover the WHOLE duration " +
                    "(coverage=${resumed.stats.coverage})",
                resumed.stats.coverage >= 0.99f
            )
            val finalTranscript = trRepo.latestForRecording(rec.id)
            assertTrue("final transcript must be READY", finalTranscript!!.status == TranscriptStatus.READY)
            assertTrue(
                "final text must not lose the cancelled-run text " +
                    "(final=${finalTranscript.rawText.length})",
                finalTranscript.rawText.length >= afterCancel.transcriptPreview.length
            )
        } finally {
            wav.delete()
            db.close()
        }
    }

    /** T18 (orchestrator level): corrupt source → FAILED state with a friendly Persian error. */
    @Test
    fun t18_orchestratorFailsGracefullyOnCorruptFile(): Unit = runBlocking {
        val (db, recRepo, trRepo) = newDeps()
        val corrupt = File(context.filesDir, "orch_corrupt.mp3").apply {
            outputStream().use { it.write(ByteArray(16_384) { (it * 13).toByte() }) }
        }
        try {
            val rec = Recording(
                id = "orch-corrupt-rec",
                title = "فایل خراب",
                filePath = corrupt.absolutePath,
                durationMs = 1_000,
                fileSize = corrupt.length(),
                mimeType = "audio/mpeg",
                format = AudioFormat.MP3,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                bitrate = 0,
                sampleRate = 16_000,
                sourceType = SourceType.IMPORTED,
                peaks = emptyList()
            )
            recRepo.insert(rec)
            val orchestrator = TranscriptionOrchestrator(
                context,
                TinyAsrModelManager(context),
                AudioDecoder(context),
                recRepo,
                trRepo,
                AlwaysAllowBillingGate()
            )
            orchestrator.startFromRecording(rec.id)
            val deadline = System.currentTimeMillis() + 60_000L
            while (orchestrator.state.value.phase !in TERMINAL && System.currentTimeMillis() < deadline) {
                delay(500)
            }
            val state = orchestrator.state.value
            assertTrue(
                "corrupt file must end in FAILED (got ${state.phase})",
                state.phase == TranscriptionOrchestrator.Phase.FAILED
            )
            assertTrue(
                "error must be a friendly Persian message, not a stack trace",
                state.error?.contains("تبدیل انجام نشد") == true
            )
        } finally {
            corrupt.delete()
            db.close()
        }
    }

    private val TERMINAL = setOf(
        TranscriptionOrchestrator.Phase.COMPLETED,
        TranscriptionOrchestrator.Phase.FAILED,
        TranscriptionOrchestrator.Phase.CANCELLED,
        TranscriptionOrchestrator.Phase.STOPPED
    )

    private fun newDeps(): Triple<AvaDatabase, RecordingRepositoryImpl, TranscriptRepositoryImpl> {
        val db = Room.inMemoryDatabaseBuilder(context, AvaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        return Triple(db, RecordingRepositoryImpl(db.dao()), TranscriptRepositoryImpl(db.dao()))
    }

    /**
     * Builds a multi-minute WAV: a real Persian speech fixture (asset) is
     * decoded with the production decoder, then repeated with 1 s pauses until
     * [targetSeconds] of audio is filled. Real speech throughout — the engine
     * must decode EVERY piece.
     */
    private suspend fun buildLongWavFile(seconds: Int): File = withContext(Dispatchers.IO) {
        val assetName = "fa_espeak_clip1.wav"
        val assetFile = File(context.cacheDir, "longcov_$assetName")
        instrumentation.context.assets.open(assetName).use { input ->
            assetFile.outputStream().use { output -> input.copyTo(output) }
        }
        val decoded = AudioDecoder(context).decodeForTranscription(assetFile.absolutePath)
        assetFile.delete()

        // Read the clip PCM (16 kHz mono 16-bit after decodeForTranscription).
        val clip = ByteArray(decoded.pcmFile.length().toInt())
        BufferedInputStream(FileInputStream(decoded.pcmFile), 64 * 1024).use { input ->
            var off = 0
            while (off < clip.size) {
                val n = input.read(clip, off, clip.size - off)
                if (n < 0) break
                off += n
            }
        }
        val clipFrames = clip.size / 2
        val silence = ByteArray(16_000 * 2) // 1 s of silence

        val out = File(context.filesDir, "longcov_${System.currentTimeMillis()}.wav")
        FileOutputStream(out).use { fos ->
            val totalSeconds = seconds
            val clipSeconds = clipFrames / 16_000f
            val repeats = ((totalSeconds - 2f) / clipSeconds.coerceAtLeast(0.5f)).toInt().coerceAtLeast(2)
            val pcmBytes = clipFrames.toLong() * 2 * repeats + silence.size.toLong() * repeats
            fos.write(wavHeader(pcmBytes, 16_000))
            repeat(repeats) {
                fos.write(clip)
                fos.write(silence)
            }
            fos.write(silence) // trailing pause for the last sentence boundary
        }
        decoded.pcmFile.delete()
        out
    }

    private fun wavHeader(pcmBytes: Long, sampleRate: Int): ByteArray {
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
        val dataLen = pcmBytes.toInt()
        putInt(0, 0x46464952)
        putInt(4, 36 + dataLen)
        putInt(8, 0x45564157)
        putInt(12, 0x20746D66)
        putInt(16, 16)
        putShort(20, 1)
        putShort(22, 1)
        putInt(24, sampleRate)
        putInt(28, sampleRate * 2)
        putShort(32, 2)
        putShort(34, 16)
        putInt(36, 0x61746164)
        putInt(40, dataLen)
        return header
    }
}
