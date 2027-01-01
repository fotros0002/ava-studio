package com.ava.studio.feature.editor

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaItem.ClippingConfiguration
import androidx.media3.exoplayer.ExoPlayer
import com.ava.studio.audio.editor.EditorEngine
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.StoppedRecording
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.SettingsRepository
import com.ava.studio.domain.usecase.SaveRecordingUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val engine: EditorEngine,
    private val repository: RecordingRepository,
    private val saveRecordingUseCase: SaveRecordingUseCase,
    private val settingsRepository: SettingsRepository,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    private val targetId: String? = savedStateHandle.get<String>("rid")

    val recordings: StateFlow<List<Recording>> = repository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val settings: StateFlow<RecordSettings> = settingsRepository.recordSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, RecordSettings())

    data class EditorUi(
        val loading: Boolean = false,
        val progress: Float = 0f,
        val data: EditorEngine.EditorData? = null,
        val selectionStartMs: Long = 0,
        val selectionEndMs: Long = 0,
        val playheadMs: Long = 0,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val pendingExport: StoppedRecording? = null,
        val message: String? = null
    )

    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui.asStateFlow()

    private var previewPlayer: ExoPlayer? = null

    init {
        targetId?.let { load(it) }
    }

    fun chooseRecording(id: String) = load(id)

    private fun load(id: String) {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, progress = 0f, message = null) }
            try {
                val rec = repository.getRecording(id) ?: error("فایل یافت نشد")
                val data = engine.open(rec, rec.bookmarks) { p ->
                    _ui.update { it.copy(progress = p) }
                }
                _ui.update {
                    it.copy(
                        loading = false,
                        data = data,
                        selectionStartMs = 0,
                        selectionEndMs = data.sourceDurationMs,
                        playheadMs = 0,
                        canUndo = false,
                        canRedo = false
                    )
                }
            } catch (t: Throwable) {
                _ui.update { it.copy(loading = false, message = "خطا در بازکردن فایل: ${t.message}") }
            }
        }
    }

    private fun sync() {
        _ui.update {
            it.copy(data = engine.current, canUndo = engine.canUndo, canRedo = engine.canRedo)
        }
    }

    fun setSelection(startMs: Long, endMs: Long) {
        val total = engine.current?.sourceDurationMs ?: return
        if (endMs > startMs) {
            _ui.update {
                it.copy(
                    selectionStartMs = startMs.coerceIn(0, total),
                    selectionEndMs = endMs.coerceIn(0, total)
                )
            }
        }
    }

    fun setPlayhead(ms: Long) {
        val total = engine.current?.sourceDurationMs ?: return
        _ui.update { it.copy(playheadMs = ms.coerceIn(0, total)) }
    }

    fun trimStart() {
        engine.trimStart(_ui.value.selectionStartMs)
        sync()
    }

    fun trimEnd() {
        engine.trimEnd(_ui.value.selectionEndMs)
        sync()
    }

    fun deleteSelection() {
        val result = engine.cutSelection(_ui.value.selectionStartMs, _ui.value.selectionEndMs)
        if (result != null) {
            sync()
            val total = engine.current?.sourceDurationMs ?: 0
            _ui.update { it.copy(selectionStartMs = 0, selectionEndMs = total) }
        }
    }

    fun splitAtPlayhead() {
        engine.splitAt(_ui.value.playheadMs)
        sync()
    }

    fun undo() {
        engine.undo()
        sync()
    }

    fun redo() {
        engine.redo()
        sync()
    }

    fun addBookmarkAtPlayhead() {
        val data = engine.current ?: return
        viewModelScope.launch {
            val existing = repository.bookmarksOf(data.original.id)
            repository.addBookmark(
                Bookmark(
                    id = java.util.UUID.randomUUID().toString(),
                    recordingId = data.original.id,
                    title = "نشانک ${existing.size + 1}",
                    timeMs = _ui.value.playheadMs
                )
            )
            val refreshed = repository.bookmarksOf(data.original.id)
            _ui.update { it.copy(data = data.copy(bookmarks = refreshed)) }
        }
    }

    fun deleteBookmark(bookmark: Bookmark) {
        val data = engine.current ?: return
        viewModelScope.launch {
            repository.deleteBookmark(bookmark.id)
            val refreshed = repository.bookmarksOf(data.original.id)
            _ui.update { it.copy(data = data.copy(bookmarks = refreshed)) }
        }
    }

    // ---- preview ----

    private fun ensurePlayer(): ExoPlayer =
        previewPlayer ?: ExoPlayer.Builder(appContext).build().also { previewPlayer = it }

    fun playSelection() {
        val ui = _ui.value
        val data = ui.data ?: return
        val clip = ClippingConfiguration.Builder()
            .setStartPositionMs(ui.selectionStartMs)
            .setEndPositionMs(ui.selectionEndMs)
            .build()
        ensurePlayer().apply {
            setMediaItem(
                MediaItem.Builder()
                    .setUri(android.net.Uri.fromFile(File(data.original.filePath)))
                    .setClippingConfiguration(clip)
                    .build()
            )
            prepare()
            play()
        }
    }

    fun playFromBookmark(bookmark: Bookmark) {
        val data = engine.current ?: return
        setPlayhead(bookmark.timeMs)
        ensurePlayer().apply {
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(data.original.filePath))))
            prepare()
            seekTo(bookmark.timeMs)
            play()
        }
    }

    fun stopPreview() {
        previewPlayer?.stop()
    }

    // ---- export ----

    fun exportNewVersion() {
        viewModelScope.launch {
            val s = settings.first()
            _ui.update { it.copy(loading = true, message = null) }
            try {
                val result = engine.export(s.format, s.bitrate.kbps, "")
                _ui.update {
                    it.copy(
                        loading = false,
                        pendingExport = result,
                        message = if (result == null) "خروجی گرفتن ناموفق بود" else null
                    )
                }
            } catch (t: Throwable) {
                _ui.update { it.copy(loading = false, message = "خطا: ${t.message}") }
            }
        }
    }

    fun confirmSaveAsNew(title: String, description: String) {
        val pending = _ui.value.pendingExport ?: return
        val originalId = _ui.value.data?.original?.id
        viewModelScope.launch {
            saveRecordingUseCase(
                stopped = pending,
                title = title,
                description = description,
                sourceType = SourceType.EDITED,
                originalRecordingId = originalId,
                peaks = pending.peaks
            )
            _ui.update { it.copy(pendingExport = null, message = "نسخه جدید ذخیره شد") }
        }
    }

    fun discardPendingExport() {
        _ui.value.pendingExport?.let { File(it.tempPath).delete() }
        _ui.update { it.copy(pendingExport = null) }
    }

    fun consumeMessage() {
        _ui.update { it.copy(message = null) }
    }

    override fun onCleared() {
        previewPlayer?.release()
        previewPlayer = null
        engine.close()
        super.onCleared()
    }
}
