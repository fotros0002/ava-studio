package com.ava.studio.feature.transcription

import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.domain.model.RecordingState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single owner of the live dictation session (Issue #7 §3 root cause #1):
 * the recorder engine and the transcriber are singletons, but the enable
 * flag used to live in per-screen ViewModels, so the Dashboard and the
 * Record tab disagreed about the very same recording. All start/stop/cancel
 * decisions now go through here, and finalization is an awaitable result so
 * the save flow can never silently drop the transcript (root cause #2).
 */
@Singleton
class LiveDictationController @Inject constructor(
    private val engine: RecorderEngine,
    private val transcriber: LiveTranscriber
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Real-time dictation state (partial text from the engine). */
    val liveState: StateFlow<LiveTranscriber.LiveState> = transcriber.liveState

    private val enabled = MutableStateFlow(false)

    /** Whether live dictation is requested for the current/next recording. */
    val liveEnabled: StateFlow<Boolean> = enabled.asStateFlow()

    /** Deferred resolved once the stopped session is finalized (null when idle). */
    private var pendingFinal: Deferred<LiveTranscriber.FinalLiveResult?>? = null

    private val lastFinal = MutableStateFlow<LiveTranscriber.FinalLiveResult?>(null)

    /** The finalized result of the last live session, if any (for saving). */
    val finalizedResult: StateFlow<LiveTranscriber.FinalLiveResult?> = lastFinal.asStateFlow()

    fun setEnabled(value: Boolean) {
        val was = enabled.value
        enabled.value = value
        if (value && !was) {
            // A recording may already be running (toggled mid-session).
            if (engine.state.value is RecordingState.Recording) startLive()
        } else if (!value && was) {
            // Turning it off discards the in-flight partial text.
            stopLive(discard = true)
        }
    }

    /** Called right after a recording session starts successfully. */
    fun onRecordingStarted() {
        if (enabled.value) startLive()
    }

    /**
     * Called right before the recorder stops. Returns immediately with an
     * awaitable result; the recorder keeps stopping in parallel.
     */
    fun onRecordingStopping(): Deferred<LiveTranscriber.FinalLiveResult?> {
        engine.removePcmListener(transcriber)
        val deferred = scope.async {
            val result = transcriber.stop()
            lastFinal.value = result
            result
        }
        pendingFinal = deferred
        return deferred
    }

    /** Called when the recording is cancelled: partial text is discarded. */
    fun onRecordingCancelled() {
        engine.removePcmListener(transcriber)
        transcriber.cancel()
        pendingFinal = null
        lastFinal.value = null
    }

    /**
     * Awaits the final result of the just-stopped session (real timeout, so a
     * stalled engine can never block saving the audio). Safe to call when no
     * live session ran — returns null.
     */
    suspend fun awaitFinalResult(timeoutMs: Long = 60_000): LiveTranscriber.FinalLiveResult? {
        val deferred = pendingFinal
        return if (deferred == null) {
            lastFinal.value
        } else try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (error: TimeoutCancellationException) {
            null
        } catch (error: kotlinx.coroutines.CancellationException) {
            null
        }
    }

    fun consumeResult() {
        pendingFinal = null
        lastFinal.value = null
    }

    fun clearError() = transcriber.clearError()

    private fun startLive() {
        engine.addPcmListener(transcriber)
        scope.launch {
            val ok = transcriber.start()
            if (!ok) {
                // Honest fallback: the toggle reflects reality; error text is visible.
                enabled.value = false
            }
        }
    }

    private fun stopLive(discard: Boolean) {
        engine.removePcmListener(transcriber)
        if (discard) {
            transcriber.cancel()
            pendingFinal = null
            lastFinal.value = null
        } else {
            onRecordingStopping()
        }
    }
}
