package com.ava.studio.transcription

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.evaluation.WerCerEvaluator
import com.ava.studio.feature.transcription.TinyAsrModelManager
import com.ava.studio.feature.transcription.TinyAsrNative
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * End-to-end tests for the offline Persian transcription pipeline, executed on a
 * real Android system image with the production JNI library (libava_transcription.so)
 * and the pinned upstream models.
 *
 * Speech fixtures are espeak-ng synthesized Persian (GPL, output audio unrestricted);
 * the maintainers' own recordings are intentionally NOT committed to the public repo
 * for privacy reasons. Real-voice quality numbers are measured separately on the host
 * runner and documented in the release report.
 *
 * Tests are ordered a/b/c/d by name prefix so the cheap checks run first and the
 * model download is amortized across the suite.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class TinyAsrPipelineInstrumentedTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val engine = TinyAsrNative()

    private class SpeechCase(
        val asset: String,
        val reference: String,
        val keywords: List<String>
    )

    private val speechCases = listOf(
        SpeechCase(
            asset = "fa_espeak_clip1.wav",
            reference = "سلام این یک آزمایش تشخیص گفتار فارسی است",
            keywords = listOf("سلام", "آزمایش", "فارسی", "گفتار")
        ),
        SpeechCase(
            asset = "fa_espeak_clip2.wav",
            reference = "امروز هوا آفتابی است و ما به پارک می‌رویم",
            keywords = listOf("امروز", "آفتابی", "پارک")
        )
    )

    @Test
    fun a_nativeLibraryLoadsOnDevice() {
        assertTrue(
            "libava_transcription.so must be present and loadable in the APK",
            TinyAsrNative.isAvailable
        )
    }

    @Test
    fun b_modelsDownloadVerifyAndLoadOnDevice() = runBlocking {
        assertTrue(TinyAsrNative.isAvailable)
        val models = TinyAsrModelManager(context).ensureModels()
        assertTrue("recognizer model must be non-empty", models.recognizer.length() > 0L)
        assertTrue("vad model must be non-empty", models.vad.length() > 0L)

        val modelHandle = engine.loadModels(
            models.recognizer.absolutePath,
            models.vad.absolutePath,
            2
        )
        assertNotEquals("tinyasr_load_file must succeed", 0L, modelHandle)
        val fileHandle = engine.createFile(modelHandle, "fa", 4)
        assertNotEquals("tinyasr_file_new(fa) must succeed", 0L, fileHandle)
        engine.freeFile(fileHandle)
        engine.freeModels(modelHandle)
    }

    @Test
    fun c_syntheticToneCompletesPipeline() = runBlocking {
        val models = TinyAsrModelManager(context).ensureModels()
        val modelHandle = engine.loadModels(
            models.recognizer.absolutePath,
            models.vad.absolutePath,
            2
        )
        try {
            val fileHandle = engine.createFile(modelHandle, "fa", 1)
            try {
                // 3 seconds of a 440 Hz sine — no speech content; the pipeline must
                // run cleanly (VAD rejects it) and report full progress.
                val samples = FloatArray(3 * 16_000) { i ->
                    (0.25 * sin(2.0 * PI * 440.0 * i / 16_000.0)).toFloat()
                }
                var offset = 0
                while (offset < samples.size) {
                    val count = min(8_000, samples.size - offset)
                    engine.push(fileHandle, samples.copyOfRange(offset, offset + count))
                    offset += count
                }
                engine.finish(fileHandle)
                var segments = 0
                while (engine.next(fileHandle) != null) segments++
                // A pure 440 Hz tone carries no speech: the VAD must reject it and
                // no transcription segments may be emitted (host reference: 3 s of
                // silence also yields zero segments and progress 0.0).
                assertEquals("pure tone must not produce segments", 0, segments)
                Log.i(TAG, "synthetic tone rejected by VAD: progress=${engine.progress(fileHandle)}")
                Unit // keep runBlocking's value Unit - JUnit4 requires void @Test methods
            } finally {
                engine.freeFile(fileHandle)
            }
        } finally {
            engine.freeModels(modelHandle)
        }
    }

    @Test
    fun d_realPersianSpeechTranscribesPersianText() = runBlocking {
        val models = TinyAsrModelManager(context).ensureModels()
        val modelHandle = engine.loadModels(
            models.recognizer.absolutePath,
            models.vad.absolutePath,
            2
        )
        try {
            val report = JSONArray()
            for (case in speechCases) {
                val transcript = transcribeAsset(modelHandle, case.asset)
                val matchedKeyword = case.keywords.firstOrNull { transcript.contains(it) }
                val metrics = WerCerEvaluator.evaluate(case.reference, transcript)
                Log.i(
                    TAG,
                    "${case.asset}: transcript=\"$transcript\" keyword=${matchedKeyword ?: "-"} " +
                        "WER=${metrics.wer} CER=${metrics.cer}"
                )
                report.put(
                    JSONObject()
                        .put("asset", case.asset)
                        .put("reference", case.reference)
                        .put("transcript", transcript)
                        .put("matchedKeyword", matchedKeyword ?: JSONObject.NULL)
                        .put("referenceWords", metrics.referenceWords)
                        .put("hypothesisWords", metrics.hypothesisWords)
                        .put("wordEdits", metrics.wordEdits)
                        .put("wer", metrics.wer.toDouble())
                        .put("cer", metrics.cer.toDouble())
                )
            }

            val outDir = File(context.filesDir, "e2e_out")
            outDir.mkdirs()
            val reportFile = File(outDir, "transcription_report.json")
            reportFile.writeText(report.toString(2))
            // Mirrored copy in the app's external files dir so CI can pull it with a
            // plain `adb pull` even when `run-as` is unavailable (root adbd images).
            context.getExternalFilesDir(null)?.let { ext ->
                val extDir = File(ext, "e2e_out").apply { mkdirs() }
                File(extDir, "transcription_report.json").writeText(report.toString(2))
            }
            // MediaStore Downloads survives the automatic post-test APK uninstall
            // (scoped storage allows writing own files to /sdcard/Download).
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "ava_e2e_transcription_report.json")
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
            Log.i(TAG, "report written to ${reportFile.absolutePath}")
            // The full JSON also goes to logcat so CI can capture it even if the
            // external-storage pull path is unavailable.
            Log.i(TAG, "E2E_REPORT_JSON ${report}")

            for (i in 0 until report.length()) {
                assertTrue(
                    "transcript for ${speechCases[i].asset} must not be blank",
                    report.getJSONObject(i).getString("transcript").isNotBlank()
                )
            }
            val anyKeywordMatched = (0 until report.length())
                .any { index -> !report.getJSONObject(index).isNull("matchedKeyword") }
            assertTrue(
                "at least one fixture must yield a recognized Persian keyword",
                anyKeywordMatched
            )
        } finally {
            engine.freeModels(modelHandle)
        }
    }

    /**
     * Same production path as TranscriptionViewModel: decode the source file through
     * the app's AudioDecoder (MediaCodec), stream 16-bit PCM as mono floats resampled
     * to 16 kHz, then drain tinyasr_file_next() segment JSON.
     */
    private suspend fun transcribeAsset(modelHandle: Long, assetName: String): String {
        val assetFile = File(context.cacheDir, assetName)
        // androidTest assets live in the TEST APK: read them through the
        // instrumentation context, not the target (app) context.
        instrumentation.context.assets.open(assetName).use { input ->
            assetFile.outputStream().use { output -> input.copyTo(output) }
        }
        val decoded = AudioDecoder(context).decodeForTranscription(assetFile.absolutePath)
        assertTrue("decoded sample rate must be positive", decoded.sampleRate > 0)
        assertTrue("decoded channels must be positive", decoded.channels > 0)

        val fileHandle = engine.createFile(modelHandle, "fa", 4)
        try {
            streamPcm(decoded.pcmFile, decoded.sampleRate, decoded.channels, fileHandle)
            engine.finish(fileHandle)
            val text = StringBuilder()
            while (true) {
                val json = engine.next(fileHandle) ?: break
                val segments = JSONArray(json)
                for (i in 0 until segments.length()) {
                    val item = segments.optJSONObject(i) ?: continue
                    val word = item.optString("text")
                    if (word.isNotBlank()) {
                        if (text.isNotEmpty() && !word.startsWith("\n")) text.append(' ')
                        text.append(word)
                    }
                }
            }
            return text.toString().trim()
        } finally {
            engine.freeFile(fileHandle)
            decoded.pcmFile.delete()
            assetFile.delete()
        }
    }

    /** Byte-for-byte replica of TranscriptionViewModel.streamPcm streaming math. */
    private suspend fun streamPcm(
        file: File,
        sampleRate: Int,
        channels: Int,
        handle: Long
    ) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val frameBytes = channels * 2
        val frame = ByteArray(frameBytes)
        val batch = FloatArray(8_000)
        var batchSize = 0
        var phase = 0L
        java.io.BufferedInputStream(java.io.FileInputStream(file), 64 * 1024).use { input ->
            while (true) {
                var offset = 0
                while (offset < frameBytes) {
                    val read = input.read(frame, offset, frameBytes - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset == 0) break
                require(offset == frameBytes) { "incomplete PCM frame read from decoder output" }
                var sum = 0f
                for (channel in 0 until channels) {
                    val index = channel * 2
                    val sample = ((frame[index + 1].toInt() shl 8) or (frame[index].toInt() and 0xff)).toShort()
                    sum += sample / 32768f
                }
                val mono = sum / channels
                phase += 16_000L
                while (phase >= sampleRate) {
                    if (batchSize == batch.size) {
                        engine.push(handle, batch.copyOf(batchSize))
                        batchSize = 0
                    }
                    batch[batchSize++] = mono
                    phase -= sampleRate
                }
            }
        }
        if (batchSize > 0) engine.push(handle, batch.copyOf(batchSize))
        Unit
    }

    private companion object {
        const val TAG = "AVA-E2E"
    }
}
