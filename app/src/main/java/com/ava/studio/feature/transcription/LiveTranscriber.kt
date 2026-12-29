package com.ava.studio.feature.transcription

import android.content.Context
import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.domain.model.TranscriptSegment
import dagger.hilt.android.qualifiers.ApplicationContext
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
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * Real-time dictation: taps the recorder's PCM stream, resamples to 16 kHz
 * mono floats and streams into the offline engine while the user speaks,
 * surfacing real engine sentences as partial text (Issue #7 §3).
 *
 * Honesty rules:
 * - The text comes only from the engine's streaming output — no synthetic words.
 * - The engine emits sentences at real boundaries (a pause ≥~0.24s, 3s of
 *   silence, or a 20s cap); the UI explains this instead of pretending.
 * - Audio overflow in the intake buffer drops the *oldest* audio and the loss
 *   is counted and surfaced — never silently discarded.
 * - On stop, the already-streamed sentences are preserved (next() is a pop
 *   iterator) and only the flushed tail is appended — nothing is lost.
 */
@Singleton
class LiveTranscriber @Inject constructor(
    @ApplicationContext context: Context,
    private val modelManager: TinyAsrModelManager
) : RecorderEngine.PcmListener {

    data class LiveState(
        val active: Boolean = false,
        val listening: Boolean = false,
        /** متن جزئی واقعی — فقط از خروجی موتور؛ پیام آمادهسازی اینجا نمیآید. */
        val partialText: String = "",
        val segmentCount: Int = 0,
        /** پیام مرحلهٔ آمادهسازی (دانلود/بارگذاری) — جدا از متن، تا transcript آلوده نشود. */
        val prepMessage: String? = null,
        /** تعداد فریمهای صوتی که بهدلیل سرریز بافر از دست رفت (شفاف گزارش میشود). */
        val droppedFrames: Long = 0L,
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

    /** PCM intake buffer: drop-oldest, never drop newest speech silently. */
    private val queue = ConcurrentLinkedQueue<ShortArray>()
    private val queueFrames = AtomicLong(0L)
    /** ≈ 50 s of 48 kHz mono audio — the live window kept while models load. */
    private val maxQueueFrames = 2_400_000L

    private var sourceSampleRate = 48_000
    private var sourceChannels = 1
    /** Total real mono frames received through the tap (atomic: recorder thread + stop). */
    private val framesReceived = AtomicLong(0L)
    private var startedAtMs = 0L

    private companion object {
        /** فاصلهٔ poll موتور — هر یک ثانیه (توجیه در workerLoop). */
        const val POLL_INTERVAL_MS = 1_000L
    }

    /** Real timestamped segments emitted during streaming (kept for the final transcript). */
    private val sessionSegments = mutableListOf<TranscriptSegment>()

    private val state = MutableStateFlow(LiveState())
    val liveState: StateFlow<LiveState> = state.asStateFlow()

    /** Called by RecorderEngine's record loop after the UI activates live STT. */
    override fun onPcm(pcm: ShortArray, frames: Int, sampleRateHz: Int, channels: Int) {
        if (!state.value.active) return
        sourceSampleRate = sampleRateHz
        sourceChannels = channels
        framesReceived.addAndGet(frames.toLong())
        val copy = pcm.copyOfRange(0, frames * channels)
        queue.offer(copy)
        queueFrames.addAndGet(frames.toLong())
        // Drop the oldest audio when the backlog grows beyond the live window;
        // the newest speech always wins and the loss is counted, never hidden.
        var dropped = 0L
        val channelsGuard = max(1, channels)
        while (queueFrames.get() > maxQueueFrames) {
            val oldest = queue.poll() ?: break
            val oldestFrames = oldest.size / channelsGuard
            queueFrames.addAndGet(-oldestFrames.toLong())
            dropped += oldestFrames
        }
        if (dropped > 0L) {
            state.value = state.value.copy(droppedFrames = state.value.droppedFrames + dropped)
        }
    }

    /**
     * Activates live transcription for the current recording session.
     * Returns false when the engine or models are unavailable (error is set).
     */
    suspend fun start(): Boolean {
        if (state.value.active) resetSession() // stale session from an abrupt previous stop
        if (!TinyAsrNative.isAvailable) {
            state.value = LiveState(error = "قابلیت تبدیل زنده در این ساخت در دسترس نیست.")
            return false
        }
        queue.clear()
        queueFrames.set(0L)
        sessionSegments.clear()
        framesReceived.set(0L)
        startedAtMs = System.currentTimeMillis()
        state.value = LiveState(active = true, listening = false)
        try {
            val models = modelManager.ensureModels { label, fraction ->
                state.value = state.value.copy(
                    error = null,
                    prepMessage = "دریافت $label ${(fraction * 100).toInt()}٪…"
                )
            }
            state.value = state.value.copy(prepMessage = "در حال آماده‌سازی…")
            withContext(Dispatchers.Default) {
                modelHandle = engine.loadModels(
                    models.recognizer.absolutePath,
                    models.vad.absolutePath,
                    max(1, Runtime.getRuntime().availableProcessors() / 2)
                )
            }
            check(modelHandle != 0L) { "بارگذاری بسته تشخیص گفتار ناموفق بود." }
            fileHandle = engine.createFile(modelHandle, "fa", 4)
            check(fileHandle != 0L) { "ساخت نشست تبدیل زنده ناموفق بود." }
            state.value = LiveState(active = true, listening = true)
            workerJob = scope.launch { workerLoop() }
            return true
        } catch (t: Throwable) {
            freeHandles()
            state.value = LiveState(
                error = "شروع تبدیل زنده ناموفق بود: ${t.message}. ضبط ادامه دارد و بعد از آماده‌شدن بسته می‌توانید دوباره فعال کنید."
            )
            return false
        }
    }

    /**
     * Stops streaming and produces the final transcript. The sentences already
     * streamed (shown as partial text) are preserved; only the flushed tail is
     * appended, because the engine's next() is a pop iterator.
     */
    suspend fun stop(): FinalLiveResult? = withContext(Dispatchers.Default) {
        if (!state.value.active) return@withContext null
        workerJob?.cancelAndJoin()
        workerJob = null
        try {
            // Drain what is still queued before finishing the engine session.
            drainQueue()
            engine.finish(fileHandle)
            // Keep everything streamed so far; append only the flushed tail.
            val text = StringBuilder(state.value.partialText)
            val segments = mutableListOf<TranscriptSegment>()
            segments.addAll(sessionSegments)
            while (true) {
                val json = engine.next(fileHandle) ?: break
                segments.addAll(parseSegments(json, text))
            }
            val durationMs = framesReceived.get() * 1000L / max(1, sourceSampleRate)
            val inferenceMs = startedAtMs.takeIf { it > 0 }?.let { System.currentTimeMillis() - it } ?: 0L
            FinalLiveResult(
                text = text.toString().trim(),
                segments = segments,
                durationMs = durationMs,
                inferenceMs = inferenceMs
            )
        } finally {
            freeHandles()
            state.value = LiveState(active = false)
        }
    }

    /** Cancels the live session and discards the partial transcript. */
    fun cancel() {
        resetSession()
        state.value = LiveState(active = false)
    }

    /** Clears a visible error so the UI can retry cleanly. */
    fun clearError() {
        if (state.value.error != null) state.value = state.value.copy(error = null)
    }

    private fun resetSession() {
        workerJob?.cancel()
        workerJob = null
        freeHandles()
        queue.clear()
        queueFrames.set(0L)
        sessionSegments.clear()
    }

    private fun freeHandles() {
        if (fileHandle != 0L) runCatching { engine.freeFile(fileHandle) }
        if (modelHandle != 0L) runCatching { engine.freeModels(modelHandle) }
        fileHandle = 0L
        modelHandle = 0L
    }

    private suspend fun workerLoop() {
        // Poll the engine at most ~once per second, INDEPENDENTLY of chunk
        // flow. Two real failure modes fixed here (both reproduced):
        // 1) per-chunk polling during the VAD warm-up window triggers the
        //    engine's pure-silence discard — its read position jumps over
        //    audio the VAD has not classified yet and speech onsets are lost
        //    (host evidence: first 2.8 s of a fixture dropped);
        // 2) polling only when a chunk was processed stops the poll entirely
        //    once the intake queue drains (audio pushed faster than real
        //    time, or after the mic pauses), so a sentence boundary reached
        //    mid-stream was never pulled out of the engine (CI evidence).
        var lastPollMs = startedAtMs
        while (currentCoroutineContext().isActive) {
            val chunk = queue.poll()
            if (chunk != null) processChunk(chunk)
            val now = System.currentTimeMillis()
            if (now - lastPollMs >= POLL_INTERVAL_MS) {
                lastPollMs = now
                drainEngineSegments()
            }
            if (chunk == null) kotlinx.coroutines.delay(50)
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
            val chunk = queue.poll() ?: break
            processChunk(chunk)
        }
        drainEngineSegments()
    }

    private suspend fun drainEngineSegments() {
        if (fileHandle == 0L) return // session already freed (cancel/stop race guard)
        while (true) {
            val json = engine.next(fileHandle) ?: break
            val text = StringBuilder(state.value.partialText)
            val added = parseSegments(json, text)
            sessionSegments.addAll(added)
            state.value = state.value.copy(
                partialText = text.toString().trim(),
                segmentCount = sessionSegments.size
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
