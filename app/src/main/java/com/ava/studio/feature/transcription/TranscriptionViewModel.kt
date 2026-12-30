package com.ava.studio.feature.transcription

import android.net.Uri
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * Thin UI layer over the single [TranscriptionOrchestrator]. The heavy work
 * (decode → interleaved streaming transcription → incremental persistence →
 * report) runs in the orchestrator's own scope, kept alive by the foreground
 * service, so leaving this screen never interrupts a long conversion.
 */
@HiltViewModel
class TranscriptionViewModel @Inject constructor(
    private val orchestrator: TranscriptionOrchestrator
) : ViewModel() {

    val task: StateFlow<TranscriptionOrchestrator.TaskState> = orchestrator.state

    val busy: Boolean
        get() = task.value.phase in setOf(
            TranscriptionOrchestrator.Phase.QUEUED,
            TranscriptionOrchestrator.Phase.PREPARING,
            TranscriptionOrchestrator.Phase.DECODING,
            TranscriptionOrchestrator.Phase.TRANSCRIBING,
            TranscriptionOrchestrator.Phase.SAVING
        )

    fun transcribe(uri: Uri) = orchestrator.startFromUri(uri)

    fun transcribeRecording(recordingId: String) = orchestrator.startFromRecording(recordingId)

    fun resumeInterrupted() = orchestrator.resume()

    fun cancel() = orchestrator.cancel()

    fun clearError() = orchestrator.clearError()
}
