package com.ava.studio.transcription

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.feature.transcription.LiveTranscriber
import com.ava.studio.feature.transcription.TinyAsrModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream

/**
 * Real-pipeline proof for LIVE dictation (Issue #7 §3), on a real Android image
 * with the production JNI library and pinned models:
 *
 * Real Persian speech PCM (decoded with the app's own AudioDecoder) is fed
 * through the exact [LiveTranscriber.onPcm] entry the RecorderEngine record
 * loop calls — same chunk size (2048 frames), same interleaved stream — while
 * a worker resamples and streams it into the engine. The test asserts that
 * REAL text appears DURING the stream (before any finish/stop), measures the
 * true first-text latency, and verifies that stopping preserves every
 * streamed sentence plus the flushed tail.
 *
 * A short trailing silence (zeros = a real pause, scenario C step «مکث») is
 * appended after the speech so the engine's sentence boundary (end-of-turn
 * head, needs ~0.24s pause + 1s lookahead) can fire without finish() —
 * exactly how a speaker naturally pauses mid-recording. No mocked results
 * anywhere: every character of text comes from tinyasr_file_next().
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LiveStreamingInstrumentedTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    private class LiveCase(
        val asset: String,
        val reference: String,
        val keywords: List<String>
    )

    private val liveCases = listOf(
        LiveCase(
            asset = "fa_espeak_clip1.wav",
            reference = "سلام این یک آزمایش تشخیص گفتار فارسی است",
            keywords = listOf("سلام", "آزمایش", "فارسی")
        )
    )

    @Test
    fun a_liveStreamShowsRealTextBeforeStopAndPreservesItAfter() = runBlocking {
        val models = TinyAsrModelManager(context).ensureModels()
        assertTrue("models must be installed", models.recognizer.length() > 0L)

        val report = JSONArray()
        for (case in liveCases) {
            val transcriber = LiveTranscriber(context, TinyAsrModelManager(context))
            val started = transcriber.start()
            assertTrue("live transcriber must start on device", started)

            try {
                val pcm = decodeToPcm(case.asset)
                val firstPartialAt = run {
                    var firstSeenAt = 0L
                    var snapshot = ""
                    val firstPushAt = System.currentTimeMillis()

                    // Continuous detector running from BEFORE the first PCM byte
                    // until the first non-blank engine partial. (A detector driven
                    // only by the chunk callback has gaps: the text can land in the
                    // window between the last callback and the wait loop below —
                    // that exact race once reported a false unmeasured latency.)
                    val detector = launch(Dispatchers.IO) {
                        while (firstSeenAt == 0L && isActive) {
                            val partial = transcriber.liveState.value.partialText
                            if (partial.isNotBlank()) {
                                firstSeenAt = System.currentTimeMillis() - firstPushAt
                                snapshot = partial.trim()
                                Log.i(TAG, "first REAL partial text after ${firstSeenAt}ms: \"$snapshot\"")
                                break
                            }
                            delay(20)
                        }
                    }
                    try {
                        streamThroughLiveTap(transcriber, pcm)
                        // The engine still needs its boundary lookahead + poll cycle
                        // after the stream ends — give it up to 60 s, no finish().
                        var waited = 0L
                        var lastDiag = 0L
                        while (transcriber.liveState.value.partialText.isBlank() && waited < 60_000) {
                            delay(250)
                            waited += 250
                            if (waited - lastDiag >= 5_000) {
                                lastDiag = waited
                                val s = transcriber.liveState.value
                                Log.i(
                                    TAG,
                                    "wait ${waited}ms: active=${s.active} listening=${s.listening} " +
                                        "segments=${s.segmentCount} partialLen=${s.partialText.length} dropped=${s.droppedFrames}"
                                )
                            }
                        }
                    } finally {
                        // Last-chance observation before cancelling: under
                        // emulator load the 250 ms wait loop can land between
                        // the detector's 20 ms polls, so the text may be seen
                        // by the wait loop first and the detector cancelled
                        // before its post-text poll (CI run 52556364450:
                        // "first-text latency must have been actually
                        // measured" while the partial text was clearly
                        // present). The latency stays a real measurement from
                        // the same firstPushAt base — never a synthetic value.
                        if (firstSeenAt == 0L) {
                            val partial = transcriber.liveState.value.partialText
                            if (partial.isNotBlank()) {
                                firstSeenAt = System.currentTimeMillis() - firstPushAt
                                snapshot = partial.trim()
                                Log.i(TAG, "first REAL partial text (last-chance read) after ${firstSeenAt}ms: \"$snapshot\"")
                            }
                        }
                        detector.cancel()
                        detector.join() // happens-before for firstSeenAt
                    }
                    val finalState = transcriber.liveState.value
                    val partialNow = finalState.partialText.trim()
                    assertTrue(
                        "partial text must appear during live streaming, before stop " +
                            "(audio=${pcm.frames} frames, latencyMs=$firstSeenAt, " +
                            "listening=${finalState.listening}, segments=${finalState.segmentCount}, " +
                            "dropped=${finalState.droppedFrames}, error=${finalState.error})",
                        partialNow.isNotBlank()
                    )
                    // The REAL measured first-text latency (from the first pushed PCM
                    // byte until the first non-blank engine partial) — the detector
                    // guarantees this is set whenever the partial text is present.
                    assertTrue(
                        "first-text latency must have been actually measured",
                        firstSeenAt > 0L
                    )
                    Triple(partialNow, firstSeenAt, pcm)
                }

                val partialText = firstPartialAt.first
                val latencyMs = firstPartialAt.second
                assertTrue(
                    "real speech keywords must be recognized live",
                    case.keywords.any { partialText.contains(it) }
                )

                // Stop must preserve everything streamed + flushed tail — no loss.
                val final = transcriber.stop()
                assertTrue("final live result must exist", final != null)
                val finalText = final!!.text.trim()
                assertTrue("final text must not be blank", finalText.isNotBlank())
                assertTrue(
                    "final text must preserve the streamed partial (no sentence loss)",
                    finalText.startsWith(partialText.take(12))
                )
                assertTrue(
                    "final text must contain the streamed partial entirely",
                    finalText.contains(partialText)
                )

                report.put(
                    JSONObject()
                        .put("asset", case.asset)
                        .put("reference", case.reference)
                        .put("partialDuringStream", partialText)
                        .put("finalText", finalText)
                        .put("firstPartialLatencyMs", latencyMs)
                        .put("segmentCount", final.segments.size)
                        .put("durationMs", final.durationMs)
                        .put("inferenceMs", final.inferenceMs)
                )
                Log.i(TAG, "LIVE_REPORT ${report.getJSONObject(report.length() - 1)}")
            } finally {
                transcriber.cancel()
            }
        }

        val outDir = File(context.filesDir, "e2e_out").apply { mkdirs() }
        File(outDir, "live_stream_report.json").writeText(report.toString(2))
        context.getExternalFilesDir(null)?.let { ext ->
            val extDir = File(ext, "e2e_out").apply { mkdirs() }
            File(extDir, "live_stream_report.json").writeText(report.toString(2))
        }
        runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "ava_live_stream_report.json")
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver
                .insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(report.toString(2).toByteArray())
                }
            }
        }
        Log.i(TAG, "E2E_LIVE_JSON $report")
        Unit
    }

    private class DecodedPcm(val pcmFile: File, val sampleRate: Int, val channels: Int, val frames: Long)

    /** Decode the fixture with the app's production AudioDecoder path. */
    private suspend fun decodeToPcm(assetName: String): DecodedPcm = withContext(Dispatchers.IO) {
        val assetFile = File(context.cacheDir, assetName)
        instrumentation.context.assets.open(assetName).use { input ->
            assetFile.outputStream().use { output -> input.copyTo(output) }
        }
        val decoded = AudioDecoder(context).decodeForTranscription(assetFile.absolutePath)
        assertTrue(decoded.sampleRate > 0 && decoded.channels > 0)
        assetFile.delete()
        DecodedPcm(decoded.pcmFile, decoded.sampleRate, decoded.channels, decoded.pcmFile.length() / (decoded.channels * 2))
    }

    /**
     * Feed the decoded PCM through the live tap exactly like RecorderEngine's
     * record loop does: 2048-frame chunks of real interleaved PCM, paced like
     * a microphone stream. A 2-second real pause is appended after the speech.
     */
    private suspend fun streamThroughLiveTap(
        transcriber: LiveTranscriber,
        pcm: DecodedPcm
    ) = withContext(Dispatchers.IO) {
        val frameBytes = pcm.channels * 2
        val chunkFrames = 2048
        val chunkBytes = chunkFrames * frameBytes
        val buffer = ByteArray(chunkBytes)
        var chunks = 0L
        BufferedInputStream(FileInputStream(pcm.pcmFile), 64 * 1024).use { input ->
            while (true) {
                var offset = 0
                while (offset < chunkBytes) {
                    val read = input.read(buffer, offset, chunkBytes - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset == 0) break
                val frames = offset / frameBytes
                val shorts = ShortArray(frames * pcm.channels)
                var i = 0
                while (i < shorts.size) {
                    shorts[i] = ((buffer[2 * i + 1].toInt() shl 8) or (buffer[2 * i].toInt() and 0xff)).toShort()
                    i++
                }
                transcriber.onPcm(shorts, frames, pcm.sampleRate, pcm.channels)
                chunks++
                if (chunks % 10 == 0L) delay(5) // gentle pacing like a real mic stream
            }
        }
        // A real speaker pause: 5 s of true silence. The engine closes a piece
        // during streaming at a confirmed end-of-turn pause (0.24 s in, needs
        // ~1.5 s lookahead) or after 3 s of silence (its LONG fallback) — 5 s
        // guarantees the fallback boundary + 1 s VAD lookahead are inside the
        // streamed audio, exactly as a speaker pausing mid-recording behaves.
        val pauseFrames = (pcm.sampleRate * 5)
        var remaining = pauseFrames
        while (remaining > 0) {
            val n = minOf(chunkFrames, remaining)
            transcriber.onPcm(ShortArray(n * pcm.channels), n, pcm.sampleRate, pcm.channels)
            remaining -= n
            delay(5)
        }
        // Give the worker time to push the tail through the engine while polling.
        var waited = 0
        while (transcriber.liveState.value.segmentCount == 0 && waited < 5_000) {
            delay(100)
            waited += 100
        }
        Unit
    }

    private companion object {
        const val TAG = "AVA-LIVE-E2E"
    }
}
