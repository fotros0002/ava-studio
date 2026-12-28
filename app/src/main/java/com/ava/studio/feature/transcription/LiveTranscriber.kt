package com.ava.studio.feature.transcription

import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.domain.model.TranscriptSegment
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * Real-time dictation: taps the recorder's PCM stream, resamples to 16 kHz
 * mono floats and streams into TinyASR while the user speaks, surfacing real
 * engine segments as partial text (Issue #7 B). No synthetic timestamps and
 * no fake progress: the text comes only from tinyasr_file_next().
 */
@Singleton
class LiveTranscriber @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: TinyAsrModelManager
) : RecorderEngine.PcmListener {

    data class LiveState(
        val active: Boolean = false,
        val listening: Boolean = false,
        val partialText: String = "",
        val segmentCount: Int = 0,
        val error: String? = null
    )

    data class FinalLiveResult(
        val text: String,
        val segments: List<TranscriptSegment>,
        val durationMs: Long,
        val inferenceMs: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = TinyAsrNative()
    private var modelHandle = 0L
    private var fileHandle = 0L
    private var workerJob: Job? = null

    private var queue = ArrayBlockingQueue<ShortArray>(256)
    private var sourceSampleRate = 48_000
    private var sourceChannels = 1
    private var framesReceived = 0L
    private val startedAtMs = MutableStateFlow(0L)

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    /** Called by RecorderEngine's record loop after the UI activates live STT. */
    override fun onPcm(pcm: ShortArray, frames: Int, sampleRateHz: Int, channels: Int) {
        if (!_state.value.active) return
        sourceSampleRate = sampleRateHz
        sourceChannels = channels
        framesReceived += frames
        // Copy: the engine pushes happen on the worker, not the record thread.
        val copy = pcm.copyOfRange(0, frames * channels)
        queue.offer(copy)
    }

    /**
     * Activates live transcription for the current recording session.
     * Returns false when the native library or models are unavailable.
     */
    suspend fun start(): Boolean {
        if (_state.value.active) return true
        if (!TinyAsrNative.isAvailable) {
            _state.value = LiveState(error = "کتابخانه بومی TinyASR در این ساخت موجود نیست.")
            return false
        }
        queue.clear()
        framesReceived = 0
        startedAtMs.value = System.currentTimeMillis()
        _state.value = LiveState(active = true, listening = false)
        try {
            val models = modelManager.ensureModels { label, fraction ->
                _state.value = _state.value.copy(
                    error = null,
                    partialText = "دریافت $label ${(fraction * 100).toInt()}٪…"
                )
            }
            withContext(Dispatchers.Default) {
                modelHandle = engine.loadModels(
                    models.recognizer.absolutePath,
                    models.vad.absolutePath,
                    max(1, Runtime.getRuntime().availableProcessors() / 2)
                )
            }
            check(modelHandle != 0L) { "بارگذاری مدل فارسی ناموفق بود." }
            fileHandle = engine.createFile(modelHandle, "fa", 4)
            check(fileHandle != 0L) { "ساخت نشست گفتار زنده ناموفق بود." }
            _state.value = LiveState(active = true, listening = true)
            workerJob = scope.launch { workerLoop() }
            return true
        } catch (t: Throwable) {
            freeHandles()
            _state.value = LiveState(error = "شروع تبدیل زنده ناموفق بود: ${t.message}")
            return false
        }
    }

    /** Stops streaming and produces the final transcript from real segments. */
    suspend fun stop(): FinalLiveResult? = withContext(Dispatchers.Default) {
        if (!_state.value.active) return@withContext null
        workerJob?.cancelAndJoin()
        workerJob = null
        try {
            // Drain what is still queued before finishing the engine session.
            drainQueue()
            engine.finish(fileHandle)
            val text = StringBuilder()
            val segments = mutableListOf<TranscriptSegment>()
            while (true) {
                val json = engine.next(fileHandle) ?: break
                segments.addAll(parseSegments(json, text))
            }
            val durationMs = framesReceived * 1000L / max(1, sourceSampleRate)
            val inferenceMs = startedAtMs.value.takeIf { it > 0 }?.let { System.currentTimeMillis() - it } ?: 0L
            FinalLiveResult(
                text = text.toString().trim(),
                segments = segments,
                durationMs = durationMs,
                inferenceMs = inferenceMs
            )
        } finally {
            freeHandles()
            _state.value = LiveState(active = false)
        }
    }

    /** Cancels the live session and discards the partial transcript. */
    fun cancel() {
        workerJob?.cancel()
        workerJob = null
        queue.clear()
        freeHandles()
        _state.value = LiveState(active = false)
    }

    private fun freeHandles() {
        if (fileHandle != 0L) runCatching { engine.freeFile(fileHandle) }
        if (modelHandle != 0L) runCatching { engine.freeModels(modelHandle) }
        fileHandle = 0L
        modelHandle = 0L
    }

    private suspend fun workerLoop() {
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            val chunk = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
            processChunk(chunk)
            drainEngineSegments()
        }
    }

    private fun processChunk(chunk: ShortArray) {
        if (fileHandle == 0L) return // session already freed (cancel/stop race guard)
        val channels = max(1, sourceChannels)
        val frames = chunk.size / channels
        val batch = FloatArray(8_000)
        var batchSize = 0
        var phase = 0L
        for (frameIndex in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += chunk[frameIndex * channels + c] / 32768f
            }
            val mono = sum / channels
            phase += 16_000L
            while (phase >= sourceSampleRate) {
                if (batchSize == batch.size) {
                    engine.push(fileHandle, batch.copyOf(batchSize))
                    batchSize = 0
                }
                batch[batchSize++] = mono
                phase -= sourceSampleRate
            }
        }
        if (batchSize > 0) engine.push(fileHandle, batch.copyOf(batchSize))
    }

    private suspend fun drainQueue() {
        while (true) {
            val chunk = queue.poll(50, TimeUnit.MILLISECONDS) ?: break
            processChunk(chunk)
        }
        drainEngineSegments()
    }

    private suspend fun drainEngineSegments() {
        if (fileHandle == 0L) return // session already freed (cancel/stop race guard)
        while (true) {
            val json = engine.next(fileHandle) ?: break
            val text = StringBuilder(_state.value.partialText)
            val added = parseSegments(json, text)
            _state.value = _state.value.copy(
                partialText = text.toString().trim(),
                segmentCount = _state.value.segmentCount + added.size
            )
        }
    }

    /** Parses engine segment JSON into real timestamped segments, appending words to [text]. */
    private fun parseSegments(json: String, text: StringBuilder): List<TranscriptSegment> {
        val out = mutableListOf<TranscriptSegment>()
        runCatching {
            val array = org.json.JSONArray(json)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val word = item.optString("text")
                if (word.isBlank()) continue
                val startSec = item.optDouble("start", Double.NaN)
                val endSec = item.optDouble("end", Double.NaN)
                if (!startSec.isNaN() && !endSec.isNaN()) {
                    val startMs = (startSec * 1000).toLong().coerceAtLeast(0)
                    val endMs = (endSec * 1000).toLong().coerceAtLeast(startMs)
                    out.add(TranscriptSegment(word, startMs, endMs))
                }
                if (text.isNotEmpty() && !word.startsWith("\n")) text.append(' ')
                text.append(word)
            }
        }
        return out
    }
}
