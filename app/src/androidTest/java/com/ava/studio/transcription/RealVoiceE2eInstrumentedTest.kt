package com.ava.studio.transcription

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.feature.transcription.TinyAsrModelManager
import com.ava.studio.feature.transcription.TinyAsrNative
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * E2E over the REAL user-provided Persian speech archive (Voice.zip from
 * Picofile). The workflow downloads the archive at runtime and pushes the
 * extracted files to /data/local/tmp/ava_e2e/ — no audio is committed to
 * the public repository (privacy + size).
 *
 * When the files are not present in a run (e.g. Picofile unreachable),
 * this test SKIPS with a transparent assumption and records the skip in
 * the report — a skip is never presented as a pass (Issue #7 I.11).
 *
 * Every file goes through the production path:
 * decode (MediaCodec) -> 16 kHz mono float streaming -> TinyASR -> text.
 * The report carries per-file specs, real transcripts, wall-clock
 * inference time and RTF. No WER is claimed here: no human-verified
 * reference exists for these clips.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class RealVoiceE2eInstrumentedTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val engine = TinyAsrNative()

    private val candidateDirs = listOf(
        File("/sdcard/Download/ava_e2e"),   // pushed with READ_EXTERNAL_STORAGE granted
        File("/data/local/tmp/ava_e2e")     // shell-readable; app read is SELinux-gated
    )

    private val audioExtensions = setOf("oga", "ogg", "opus", "mp3", "wav", "m4a")

    private fun voiceFiles(): List<File> = candidateDirs.firstNotNullOfOrNull { dir ->
        val files = dir.listFiles()?.filter {
            it.isFile && it.extension.lowercase() in audioExtensions && it.length() > 0L
        }?.sortedBy { it.name }?.takeIf { it.isNotEmpty() }
        files
    } ?: emptyList()

    @Test
    fun z_realVoiceArchiveTranscribesPersianSpeech() = runBlocking {
        val files = voiceFiles()
        val report = JSONObject()

        if (files.isEmpty()) {
            // Transparent environment-dependent skip — visible in the report.
            report.put("status", "SKIPPED_ENVIRONMENT")
            report.put(
                "reason",
                "Voice.zip files were not pushed to /data/local/tmp/ava_e2e in this run " +
                    "(Picofile download unavailable in CI). No claim of real-voice E2E is made."
            )
            writeReport(report)
            assumeTrue("Voice.zip files not provided; test transparently skipped", false)
            return@runBlocking
        }

        report.put("status", "EXECUTED")
        report.put("fileCount", files.size)
        val models = TinyAsrModelManager(context).ensureModels()
        val modelHandle = engine.loadModels(
            models.recognizer.absolutePath,
            models.vad.absolutePath,
            maxOf(1, Runtime.getRuntime().availableProcessors() / 2)
        )
        try {
            assertTrue("models must load", modelHandle != 0L)
            val results = JSONArray()
            for (file in files) {
                val entry = transcribeRealFile(modelHandle, file)
                results.put(entry)
                Log.i(
                    TAG,
                    "${entry.getString("file")}: duration=${entry.getLong("durationMs")}ms " +
                        "inference=${entry.getLong("inferenceMs")}ms RTF=${entry.optDouble("rtf", -1.0)}"
                )
            }
            report.put("results", results)
            writeReport(report)
            // Every real speech file must yield a non-blank Persian transcript.
            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                assertTrue(
                    "transcript for ${item.getString("file")} must not be blank",
                    item.getString("transcript").isNotBlank()
                )
            }
        } finally {
            engine.freeModels(modelHandle)
        }
    }

    private suspend fun transcribeRealFile(modelHandle: Long, file: File): JSONObject {
        val startedAt = System.currentTimeMillis()
        val decoded = AudioDecoder(context).decodeForTranscription(file.absolutePath)
        assertTrue("decode must succeed for ${file.name}", decoded.sampleRate > 0 && decoded.channels > 0)

        val fileHandle = engine.createFile(modelHandle, "fa", 4)
        try {
            streamPcm(decoded.pcmFile, decoded.sampleRate, decoded.channels, fileHandle)
            engine.finish(fileHandle)
            val text = StringBuilder()
            var segmentCount = 0
            while (true) {
                val json = engine.next(fileHandle) ?: break
                val words = JSONArray(json)
                for (i in 0 until words.length()) {
                    val item = words.optJSONObject(i) ?: continue
                    val word = item.optString("text")
                    if (word.isBlank()) continue
                    segmentCount++
                    if (text.isNotEmpty() && !word.startsWith("\n")) text.append(' ')
                    text.append(word)
                }
            }
            val inferenceMs = System.currentTimeMillis() - startedAt
            val durationSec = decoded.durationMs / 1000.0
            return JSONObject()
                .put("file", file.name)
                .put("sizeBytes", file.length())
                .put("codecContainer", file.extension.lowercase())
                .put("sampleRate", decoded.sampleRate)
                .put("channels", decoded.channels)
                .put("durationMs", decoded.durationMs)
                .put("segmentCount", segmentCount)
                .put("transcript", text.toString().trim())
                .put("inferenceMs", inferenceMs)
                .put("rtf", if (durationSec > 0) inferenceMs / 1000.0 / durationSec else JSONObject.NULL)
        } finally {
            engine.freeFile(fileHandle)
            decoded.pcmFile.delete()
        }
    }

    private fun writeReport(report: JSONObject) {
        val json = report.toString(2)
        val internal = File(context.filesDir, "e2e_out").apply { mkdirs() }
        File(internal, "real_voice_report.json").writeText(json)
        context.getExternalFilesDir(null)?.let { ext ->
            val extDir = File(ext, "e2e_out").apply { mkdirs() }
            File(extDir, "real_voice_report.json").writeText(json)
        }
        // MediaStore Downloads survives the automatic post-test APK uninstall
        // (scoped storage allows writing own files to /sdcard/Download).
        writeViaMediaStore("ava_e2e_real_voice_report.json", json)
        Log.i(TAG, "REAL_VOICE_REPORT_JSON $report")
    }

    private fun writeViaMediaStore(name: String, json: String) {
        runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = context.contentResolver
                .insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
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
        const val TAG = "AVA-E2E-REAL"
    }
}
