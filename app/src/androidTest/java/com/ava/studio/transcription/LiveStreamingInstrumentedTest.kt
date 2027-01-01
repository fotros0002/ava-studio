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
 * Real-pipeline proof for LIVE dictation (session API), on a real Android image
 * with the production JNI library and pinned models:
 *
 * Real Persian speech PCM (decoded with the app's own AudioDecoder) is fed
 * through the exact [LiveTranscriber.onPcm] entry the RecorderEngine record
 * loop calls — same chunk size (2048 frames), same interleaved stream — while
 * a worker resamples and streams it into the engine SESSION (commit/partial
 * events). The test asserts that REAL text appears DURING the stream (before
 * any finish/stop), measures the true first-text latency, and verifies that
 * stopping preserves the committed text plus the flushed tail.
 *
 * A trailing silence (zeros = a real pause, scenario C step «مکث») is appended
 * after the speech so the engine's sentence boundary can fire without finish()
 * — exactly how a speaker naturally pauses mid-recording. No mocked results
 * anywhere: every character of text comes from the engine's session events.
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

                    /** liveVisible = committed + temporary text — both REAL engine output. */
                    fun liveVisible(): String {
                        val s = transcriber.liveState.value
                        return listOf(s.committedText, s.partialText)
                            .filter { it.isNotBlank() }.joinToString(" ")
                    }

                    // Continuous detector running from BEFORE the first PCM byte
                    // until the first non-blank engine text (commit or partial).
                    val detector = launch(Dispatchers.IO) {
                        while (firstSeenAt == 0L && isActive) {
                            val visible = liveVisible()
                            if (visible.isNotBlank()) {
                                firstSeenAt = System.currentTimeMillis() - firstPushAt
                                snapshot = visible.trim()
                                Log.i(TAG, "first REAL live text after ${firstSeenAt}ms: \"$snapshot\"")
                                break
                            }
                            delay(20)
                        }
                    }
                    try {
                        streamThroughLiveTap(transcriber, pcm)
                        // The engine still needs its boundary lookahead after the
                        // stream ends — give it up to 60 s, no finish().
                        var waited = 0L
                        var lastDiag = 0L
                        while (liveVisible().isBlank() && waited < 60_000) {
                            delay(250)
                            waited += 250
                            if (waited - lastDiag >= 5_000) {
                                lastDiag = waited
                                val s = transcriber.liveState.value
                                Log.i(
                                    TAG,
                                    "wait ${waited}ms: active=${s.active} listening=${s.listening} " +
                                        "committedLen=${s.committedText.length} partialLen=${s.partialText.length} " +
                                        "segments=${s.segmentCount} dropped=${s.droppedFrames}"
                                )
                            }
                        }
                    } finally {
                        if (firstSeenAt == 0L) {
                            val visible = liveVisible()
                            if (visible.isNotBlank()) {
                                firstSeenAt = System.currentTimeMillis() - firstPushAt
                                snapshot = visible.trim()
                                Log.i(TAG, "first REAL live text (last-chance read) after ${firstSeenAt}ms: \"$snapshot\"")
                            }
                        }
                        detector.cancel()
                        detector.join() // happens-before for firstSeenAt
                    }
                    val finalState = transcriber.liveState.value
                    val visibleNow = listOf(finalState.committedText, finalState.partialText)
                        .filter { it.isNotBlank() }.joinToString(" ").trim()
                    assertTrue(
                        "real live text must appear during streaming, before stop " +
                            "(audio=${pcm.frames} frames, latencyMs=$firstSeenAt, " +
                            "listening=${finalState.listening}, committedLen=${finalState.committedText.length}, " +
                            "partialLen=${finalState.partialText.length}, dropped=${finalState.droppedFrames}, " +
                            "error=${finalState.error})",
                        visibleNow.isNotBlank()
                    )
                    // The REAL measured first-text latency (from the first pushed PCM
                    // byte until the first non-blank engine text) — the detector
                    // guarantees this is set whenever live text is present.
                    assertTrue(
                        "first-text latency must have been actually measured",
                        firstSeenAt > 0L
                    )
                    Triple(visibleNow, firstSeenAt, pcm)
                }

                val liveText = firstPartialAt.first
                val latencyMs = firstPartialAt.second
                assertTrue(
                    "real speech keywords must be recognized live",
                    case.keywords.any { liveText.contains(it) }
                )

                // Stop must preserve the committed text — no loss of what was shown.
                val final = transcriber.stop()
                assertTrue("final live result must exist", final != null)
                val finalText = final!!.text.trim()
                assertTrue("final text must not be blank", finalText.isNotBlank())
                assertTrue(
                    "final text must keep the recognized keywords",
                    case.keywords.any { finalText.contains(it) }
                )
                assertTrue("final segments must carry real timestamps", final.segments.isNotEmpty())

                report.put(
                    JSONObject()
                        .put("asset", case.asset)
                        .put("reference", case.reference)
                        .put("liveDuringStream", liveText)
                        .put("finalText", finalText)
                        .put("firstTextLatencyMs", latencyMs)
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
        // Give the worker time to push the tail through the engine.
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
