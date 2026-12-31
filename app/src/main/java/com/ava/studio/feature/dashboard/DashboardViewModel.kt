package com.ava.studio.feature.dashboard

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.audio.recording.RecorderEngine
import com.ava.studio.audio.recording.RecordingService
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.BookmarkMark
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingState
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.StorageStats
import com.ava.studio.domain.model.StoppedRecording
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptSegment
import com.ava.studio.domain.model.TranscriptStatus
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.SettingsRepository
import com.ava.studio.domain.repository.TranscriptRepository
import com.ava.studio.domain.usecase.DeleteRecordingsUseCase
import com.ava.studio.domain.usecase.SaveRecordingUseCase
import com.ava.studio.feature.transcription.LiveDictationController
import com.ava.studio.feature.transcription.LiveTranscriber
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val engine: RecorderEngine,
    private val settingsRepository: SettingsRepository,
    recordingRepository: RecordingRepository,
    private val transcriptRepository: TranscriptRepository,
    private val liveController: LiveDictationController,
    private val saveRecordingUseCase: SaveRecordingUseCase,
    private val deleteRecordingsUseCase: DeleteRecordingsUseCase,
    private val fileManager: AudioFileManager,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    val state: StateFlow<RecordingState> = engine.state
    val level: StateFlow<Float> = engine.level
    val bands: StateFlow<FloatArray> = engine.bands
    val livePeaks: StateFlow<List<Float>> = engine.livePeaks
    val liveSizeBytes: StateFlow<Long> = engine.liveSizeBytes
    val liveBookmarks: StateFlow<List<BookmarkMark>> = engine.liveBookmarks
    val lastStopped: StateFlow<StoppedRecording?> = engine.lastStopped
    val error: StateFlow<String?> = engine.error

    /** Live dictation state (real partial text from the offline engine). */
    val liveState: StateFlow<LiveTranscriber.LiveState> = liveController.liveState

    /** Whether live dictation is requested — single source of truth across tabs. */
    val liveEnabled: StateFlow<Boolean> = liveController.liveEnabled

    /** The finalized result of the last live session, if any. */
    val liveResult: StateFlow<LiveTranscriber.FinalLiveResult?> = liveController.finalizedResult

    /** ضبطی که پس از ذخیره باید خودکار «تبدیل به متن» شود (CTA پس از پایان ضبط). */
    private val _pendingTranscribe = MutableStateFlow<String?>(null)
    val pendingTranscribeRecordingId: StateFlow<String?> = _pendingTranscribe.asStateFlow()

    val settings: StateFlow<RecordSettings> = settingsRepository.recordSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, RecordSettings())

    val recordings: StateFlow<List<Recording>> = recordingRepository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val storage: StateFlow<StorageStats> = recordings
        .map { fileManager.storageStats(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StorageStats(0, 0, 0))

    private val _micName = MutableStateFlow(detectedMicName())
    val micName: StateFlow<String> = _micName.asStateFlow()

    private var previewPlayer: ExoPlayer? = null

    fun refreshMic() {
        _micName.value = detectedMicName()
    }

    fun startRecording() {
        if (engine.start(settings.value)) {
            RecordingService.start(appContext)
            refreshMic()
            liveController.onRecordingStarted()
        }
    }

    /** Enables/disables real-time dictation — one owner, shared across tabs. */
    fun setLiveTranscription(enabled: Boolean) = liveController.setEnabled(enabled)

    fun clearLiveError() = liveController.clearError()

    fun pauseRecording() = engine.pause()
    fun resumeRecording() = engine.resume()
    fun stopRecording() {
        // Finalization is awaitable — the save flow below never races it.
        liveController.onRecordingStopping()
        engine.stop()
    }

    fun cancelRecording() {
        liveController.onRecordingCancelled()
        engine.cancel()
    }
    fun addBookmark() = engine.addBookmark()
    fun dismissError() = engine.dismissError()

    fun saveRecording(title: String, description: String = "") {
        val stopped = lastStopped.value ?: return
        viewModelScope.launch {
            val saved = saveRecordingUseCase(
                stopped = stopped,
                title = title,
                description = description,
                sourceType = SourceType.RECORDED,
                originalRecordingId = null,
                peaks = stopped.peaks
            )
            saveLiveResultIfAny(saved)
            engine.consumeStopped()
        }
    }

    /** ذخیره + شروع فوری تبدیل به متن برای همان ضبط (CTA پس از پایان ضبط). */
    fun saveAndTranscribe(title: String, description: String = "") {
        val stopped = lastStopped.value ?: return
        viewModelScope.launch {
            val saved = saveRecordingUseCase(
                stopped = stopped,
                title = title,
                description = description,
                sourceType = SourceType.RECORDED,
                originalRecordingId = null,
                peaks = stopped.peaks
            )
            saveLiveResultIfAny(saved)
            engine.consumeStopped()
            _pendingTranscribe.value = saved.id
        }
    }

    fun consumePendingTranscribe() {
        _pendingTranscribe.value = null
    }

    /** Awaits the live finalization with a real timeout — no more save race. */
    private suspend fun saveLiveResultIfAny(recording: Recording) {
        val live = liveController.awaitFinalResult()
        if (live != null && (live.text.isNotBlank() || live.segments.isNotEmpty())) {
            saveLiveTranscript(recording, live)
        }
        liveController.consumeResult()
    }

    private suspend fun saveLiveTranscript(recording: Recording, live: LiveTranscriber.FinalLiveResult) {
        val now = System.currentTimeMillis()
        transcriptRepository.insert(
            Transcript(
                id = java.util.UUID.randomUUID().toString(),
                title = recording.title,
                recordingId = recording.id,
                audioPath = recording.filePath,
                audioDurationMs = recording.durationMs,
                audioSizeBytes = recording.fileSize,
                language = "fa",
                engine = "TinyASR",
                engineVersion = "39021c5",
                rawText = live.text,
                editedText = "",
                segments = live.segments,
                createdAt = now,
                updatedAt = now,
                status = if (live.text.isBlank()) TranscriptStatus.FAILED else TranscriptStatus.READY
            )
        )
    }

    fun discardRecording() {
        lastStopped.value?.let { File(it.tempPath).delete() }
        liveController.consumeResult()
        engine.consumeStopped()
    }

    fun playPreview(path: String) {
        ensurePreviewPlayer().apply {
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(path))))
            prepare()
            play()
        }
    }

    fun stopPreview() {
        previewPlayer?.stop()
    }

    private fun ensurePreviewPlayer(): ExoPlayer =
        previewPlayer ?: ExoPlayer.Builder(appContext).build().also { previewPlayer = it }

    private fun detectedMicName(): String {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val devices = am?.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: return "میکروفون دستگاه"
        return when {
            devices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP } -> "میکروفون بلوتوث"
            devices.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET } -> "میکروفون هندزفری متصل"
            devices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC } -> "میکروفون داخلی دستگاه"
            else -> "میکروفون دستگاه"
        }
    }

    override fun onCleared() {
        previewPlayer?.release()
        previewPlayer = null
        super.onCleared()
    }
}
