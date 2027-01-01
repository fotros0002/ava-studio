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
 * Real-time dictation on the engine's streaming SESSION API (Issue: live STT
 * must show text while the user is still speaking).
 *
 * Why the session API and not the file API: the file transcriber only emits a
 * piece when a sentence boundary (EOU pause / 3 s silence / 20 s cap) is
 * reached, so continuous speech showed nothing for tens of seconds. The
 * session API emits real JSON events on every 320 ms push:
 *   {"type":"commit","words":[...]}  — final words, never change
 *   {"type":"replace","words":[...]} — at finish: the whole text re-formatted
 *   {"type":"partial","open":[...],"tail":[...]} — not-yet-final words
 *   {"type":"eou","at":s,"p":P}      — diagnostics
 * Host evidence (real Persian model + real speech): first partial ≈ 0.09 s.
 *
 * Honesty rules:
 * - Text comes only from engine events — no synthetic words.
 * - Committed (final) and partial (temporary) text are kept separate and the
 *   UI shows them distinctly.
 * - Audio overflow in the intake buffer drops the *oldest* audio, counts the
 *   loss and surfaces it — never silently discarded.
 * - On stop, everything already committed is preserved; only the flushed tail
 *   is appended.
 */
@Singleton
class LiveTranscriber @Inject constructor(
    @ApplicationContext @Suppress("unused") context: Context,
    private val modelManager: TinyAsrModelManager
) : RecorderEngine.PcmListener {

    data class LiveState(
        val active: Boolean = false,
        val listening: Boolean = false,
        /** متن قطعی — از رویدادهای commit موتور؛ دیگر تغییر نمی‌کند. */
        val committedText: String = "",
        /** متن موقت — هنوز نهایی نشده (open + tail رویداد partial). */
        val partialText: String = "",
        val segmentCount: Int = 0,
        /** پیام مرحلهٔ آمادهسازی (دانلود/بارگذاری) — جدا از متن. */
        val prepMessage: String? = null,
        /** تعداد فریمهای صوتی که بهدلیل سرریز بافر از دست رفت. */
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
    private var sessionHandle = 0L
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
        /** قابله‌های موتور با هر push پردازش می‌شوند؛ polling جدا لازم نیست. */
        const val IDLE_DELAY_MS = 50L
    }

    /** Real timestamped segments emitted by commit events (kept for the final transcript). */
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
            sessionHandle = engine.createSession(modelHandle, "fa", 4, lowCpu = false)
            check(sessionHandle != 0L) { "ساخت نشست تبدیل زنده ناموفق بود." }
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
     * Stops streaming and produces the final transcript. Everything already
     * committed is preserved; finish events (including a full re-formatting
     * replace) are applied on top.
     */
    suspend fun stop(): FinalLiveResult? = withContext(Dispatchers.Default) {
        if (!state.value.active) return@withContext null
        workerJob?.cancelAndJoin()
        workerJob = null
        try {
            // Drain what is still queued before finishing the engine session.
            drainQueue()
            finishSessionEvents(engine.finishSession(sessionHandle))
            val durationMs = framesReceived.get() * 1000L / max(1, sourceSampleRate)
            val inferenceMs = startedAtMs.takeIf { it > 0 }?.let { System.currentTimeMillis() - it } ?: 0L
            val (committed, segments) = synchronized(sessionSegments) {
                Pair(committedSnapshot(), sessionSegments.toList())
            }
            FinalLiveResult(
                text = committed,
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
        synchronized(sessionSegments) { sessionSegments.clear() }
    }

    private fun freeHandles() {
        if (sessionHandle != 0L) runCatching { engine.freeSession(sessionHandle) }
        if (modelHandle != 0L) runCatching { engine.freeModels(modelHandle) }
        sessionHandle = 0L
        modelHandle = 0L
    }

    private suspend fun workerLoop() {
        // The session API returns its events directly from every push, so the
        // loop only drains the intake queue; no polling clock is needed.
        while (currentCoroutineContext().isActive) {
            val chunk = queue.poll()
            if (chunk != null) {
                processChunk(chunk)
            } else {
                kotlinx.coroutines.delay(IDLE_DELAY_MS)
            }
        }
    }

    private fun processChunk(chunk: ShortArray) {
        if (sessionHandle == 0L) return // session already freed (cancel/stop race guard)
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
                    pushBatch(batch.copyOf(batchSize))
                    batchSize = 0
                }
                batch[batchSize++] = mono
                phase -= sourceSampleRate
            }
        }
        if (batchSize > 0) pushBatch(batch.copyOf(batchSize))
    }

    /** Feeds one batch into the session and applies the returned events. */
    private fun pushBatch(samples: FloatArray) {
        val events = engine.pushSession(sessionHandle, samples) ?: return
        applyEvents(events)
    }

    private suspend fun drainQueue() {
        while (true) {
            val chunk = queue.poll() ?: break
            processChunk(chunk)
        }
    }

    private fun finishSessionEvents(events: String?) {
        if (events != null) applyEvents(events)
    }

    // ---- event parsing ----

    private fun applyEvents(json: String) {
        runCatching {
            val array = org.json.JSONArray(json)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                when (item.optString("type")) {
                    "commit" -> {
                        val words = item.optJSONArray("words") ?: continue
                        val (text, segments) = wordsToText(words)
                        if (text.isNotBlank()) {
                            synchronized(sessionSegments) {
                                sessionSegments.addAll(segments)
                                val newText = joinCommitted(committedSnapshot(), text)
                                state.value = state.value.copy(
                                    committedText = newText,
                                    partialText = "",
                                    segmentCount = sessionSegments.size
                                )
                            }
                        }
                    }
                    "replace" -> {
                        val words = item.optJSONArray("words") ?: continue
                        val (text, segments) = wordsToText(words)
                        synchronized(sessionSegments) {
                            sessionSegments.clear()
                            sessionSegments.addAll(segments)
                            state.value = state.value.copy(
                                committedText = text,
                                partialText = "",
                                segmentCount = sessionSegments.size
                            )
                        }
                    }
                    "partial" -> {
                        val open = item.optJSONArray("open")
                        val tail = item.optJSONArray("tail")
                        val openText = open?.let { wordsToText(it).first } ?: ""
                        val tailText = tail?.let { wordsToText(it).first } ?: ""
                        val partial = listOf(openText, tailText).filter { it.isNotBlank() }
                            .joinToString(" ")
                        state.value = state.value.copy(partialText = partial)
                    }
                    // "eou": diagnostics only — no UI change.
                }
            }
        }
    }

    /** Joins a committed chunk onto the committed text with the engine's spacing rules. */
    private fun joinCommitted(current: String, addition: String): String {
        if (current.isBlank()) return addition
        if (addition.startsWith("\n")) return current + addition
        return "$current $addition"
    }

    private fun committedSnapshot(): String = state.value.committedText

    /** Converts the event's word array into joined text + real timestamped segments. */
    private fun wordsToText(words: org.json.JSONArray): Pair<String, List<TranscriptSegment>> {
        val text = StringBuilder()
        val segments = mutableListOf<TranscriptSegment>()
        for (i in 0 until words.length()) {
            val item = words.optJSONObject(i) ?: continue
            val word = item.optString("text")
            if (word.isBlank()) continue
            val startSec = item.optDouble("start", Double.NaN)
            val endSec = item.optDouble("end", Double.NaN)
            if (!startSec.isNaN() && !endSec.isNaN()) {
                val startMs = (startSec * 1000).toLong().coerceAtLeast(0)
                val endMs = (endSec * 1000).toLong().coerceAtLeast(startMs)
                segments.add(TranscriptSegment(word, startMs, endMs))
            }
            if (text.isNotEmpty() && !word.startsWith("\n")) text.append(' ')
            text.append(word)
        }
        return Pair(text.toString(), segments)
    }
}
