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
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.SettingsRepository
import com.ava.studio.domain.usecase.DeleteRecordingsUseCase
import com.ava.studio.domain.usecase.SaveRecordingUseCase
import androidx.media3.common.AudioAttributes as ExoAudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ava.studio.domain.model.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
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

    val settings: StateFlow<RecordSettings> = settingsRepository.recordSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, RecordSettings())

    val recordings: StateFlow<List<Recording>> = recordingRepository.observeRecordings()
        // Keep the dashboard's Recent Recordings deterministic even if a repository
        // implementation changes its SQL ordering: newest saved item is always first.
        .map { items -> items.sortedByDescending(Recording::createdAt) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val storage: StateFlow<StorageStats> = recordings
        .map { fileManager.storageStats(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StorageStats(0, 0, 0))

    private val _micName = MutableStateFlow(detectedMicName())
    val micName: StateFlow<String> = _micName.asStateFlow()

    /** Redesign 2026-12-14: header theme toggle (SYSTEM → LIGHT → DARK). */
    val themeMode: StateFlow<ThemeMode> = settingsRepository.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    fun cycleTheme() {
        val next = when (themeMode.value) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        viewModelScope.launch { settingsRepository.setThemeMode(next) }
    }

    // ---- inline preview player (Recent Recordings — bug #4 fix) ----
    // Tapping Play on a recent-recording row plays/pauses right there, without
    // leaving the screen. Tapping the title/waveform opens the player detail
    // page instead (which auto-plays) — the two-step play flow is gone.

    private var inlinePlayer: ExoPlayer? = null
    private val _inlinePlayingId = MutableStateFlow<String?>(null)
    val inlinePlayingId: StateFlow<String?> = _inlinePlayingId.asStateFlow()
    private val _inlineIsPlaying = MutableStateFlow(false)
    val inlineIsPlaying: StateFlow<Boolean> = _inlineIsPlaying.asStateFlow()

    private val inlineListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _inlineIsPlaying.value = isPlaying
        }
    }

    private fun ensureInlinePlayer(): ExoPlayer =
        inlinePlayer ?: ExoPlayer.Builder(appContext).build().also {
            it.setAudioAttributes(
                ExoAudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true // respect audio focus so a call/other app pauses the preview
            )
            it.addListener(inlineListener)
            inlinePlayer = it
        }

    /** Inline play/pause toggle on the row itself (bug #4). */
    fun toggleInline(rec: Recording) {
        val p = ensureInlinePlayer()
        if (_inlinePlayingId.value == rec.id) {
            if (p.isPlaying) p.pause() else p.play()
        } else {
            p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(rec.filePath))))
            p.prepare()
            p.play()
            _inlinePlayingId.value = rec.id
        }
    }

    /** Stop inline preview (called before opening the detail page). */
    fun stopInline() {
        inlinePlayer?.stop()
        _inlinePlayingId.value = null
        _inlineIsPlaying.value = false
    }

    private var previewPlayer: ExoPlayer? = null

    fun refreshMic() {
        _micName.value = detectedMicName()
    }

    /**
     * UX-01 fix: engine.start() builds AudioRecord and the encoder (MediaCodec
     * configure/start for M4A can take 100+ ms on slow devices). It used to run
     * on the main thread; now it runs on the Default dispatcher while the
     * engine reports the honest PREPARING state to the UI.
     */
    fun startRecording() {
        viewModelScope.launch(Dispatchers.Default) {
            if (engine.start(settings.value)) {
                RecordingService.start(appContext)
                refreshMic()
            }
        }
    }

    fun pauseRecording() = engine.pause()
    fun resumeRecording() = engine.resume()

    /**
     * QA fix: stop() joins the worker thread and finalizes the encoded file;
     * running that on the main thread caused jank/ANR risk for long recordings.
     */
    fun stopRecording() {
        viewModelScope.launch(Dispatchers.Default) { engine.stop() }
    }

    fun cancelRecording() {
        viewModelScope.launch(Dispatchers.Default) { engine.cancel() }
    }

    fun addBookmark() = engine.addBookmark()
    fun dismissError() = engine.dismissError()

    fun saveRecording(title: String, description: String = "") {
        val stopped = lastStopped.value ?: return
        viewModelScope.launch {
            saveRecordingUseCase(
                stopped = stopped,
                title = title,
                description = description,
                sourceType = SourceType.RECORDED,
                originalRecordingId = null,
                peaks = stopped.peaks
            )
            engine.consumeStopped()
            // UX-03 fix: saving used to close the dialog with no confirmation —
            // the user could never tell whether the take actually landed in the
            // archive. A Toast fires only AFTER the use case completed (file
            // copied + DB row inserted), so the message is always truthful.
            android.widget.Toast.makeText(
                appContext,
                "«$title» در آرشیو ذخیره شد",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    fun discardRecording() {
        lastStopped.value?.let { File(it.tempPath).delete() }
        engine.consumeStopped()
    }

    /** Redesign 2026-12-14: delete straight from the Recent Recordings menu. */
    fun deleteRecording(id: String) {
        viewModelScope.launch { deleteRecordingsUseCase(listOf(id)) }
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
        inlinePlayer?.release()
        inlinePlayer = null
        super.onCleared()
    }
}
