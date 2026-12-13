package com.ava.studio.feature.recordings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes as ExoAudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.core.content.FileProvider
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.audio.processing.AudioSplitManager
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.LibraryOps
import com.ava.studio.domain.model.LibraryState
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingFilter
import com.ava.studio.domain.model.RecordingSort
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.usecase.DeleteRecordingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    private val repository: RecordingRepository,
    private val deleteRecordingsUseCase: DeleteRecordingsUseCase,
    private val fileManager: AudioFileManager,
    private val decoder: AudioDecoder,
    private val splitManager: AudioSplitManager,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    private val _libraryState = MutableStateFlow(LibraryState())
    val libraryState: StateFlow<LibraryState> = _libraryState.asStateFlow()

    val recordings: StateFlow<List<Recording>> = repository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val filtered: StateFlow<List<Recording>> = combine(recordings, _libraryState) { list, state ->
        applyLibraryState(list, state)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _shareIntent = MutableSharedFlow<Intent>(replay = 0)
    val shareIntent = _shareIntent

    private val _pendingShare = MutableStateFlow<Recording?>(null)
    val pendingShare: StateFlow<Recording?> = _pendingShare.asStateFlow()

    private val _splitParts = MutableStateFlow<List<AudioSplitManager.Part>>(emptyList())
    val splitParts: StateFlow<List<AudioSplitManager.Part>> = _splitParts.asStateFlow()

    /** 0f..1f while a split is running, null when idle. */
    private val _splitProgress = MutableStateFlow<Float?>(null)
    val splitProgress: StateFlow<Float?> = _splitProgress.asStateFlow()

    // Part preview player for the split picker (audition each part before sharing)
    private var partPlayer: ExoPlayer? = null
    private val _previewPath = MutableStateFlow<String?>(null)
    val previewPath: StateFlow<String?> = _previewPath.asStateFlow()

    private val _pendingExportTitle = MutableStateFlow<Recording?>(null)
    val pendingExport: StateFlow<Recording?> = _pendingExportTitle.asStateFlow()

    private val _exportNonce = MutableStateFlow(0L)
    val exportNonce: StateFlow<Long> = _exportNonce.asStateFlow()

    // ---- inline preview player (bug #4 redesign 2026-12-14) ----
    // The library Play circle plays/pauses in place; opening the detail page
    // (title/waveform tap) stops the preview and auto-plays there instead.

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
                true
            )
            it.addListener(inlineListener)
            inlinePlayer = it
        }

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

    fun stopInline() {
        inlinePlayer?.stop()
        _inlinePlayingId.value = null
        _inlineIsPlaying.value = false
    }

    override fun onCleared() {
        inlinePlayer?.release()
        inlinePlayer = null
        partPlayer?.release()
        partPlayer = null
        super.onCleared()
    }

    fun applyLibraryState(list: List<Recording>, state: LibraryState): List<Recording> {
        // Delegate to the pure pipeline in the domain layer (unit-tested);
        // kept for backwards compatibility of the public API.
        return LibraryOps.apply(list, state)
    }

    fun setQuery(q: String) { _libraryState.value = _libraryState.value.copy(query = q) }
    fun setFilter(f: RecordingFilter) { _libraryState.value = _libraryState.value.copy(filter = f) }
    fun setSort(s: RecordingSort) { _libraryState.value = _libraryState.value.copy(sort = s) }
    fun toggleGrid() { _libraryState.value = _libraryState.value.copy(gridMode = !_libraryState.value.gridMode) }

    fun toggleSelect(id: String) {
        _selection.value = _selection.value.toMutableSet().apply {
            if (!add(id)) remove(id)
        }
    }

    fun clearSelection() { _selection.value = emptySet() }

    fun toggleFavorite(id: String) {
        viewModelScope.launch {
            repository.getRecording(id)?.let { repository.setFavorite(id, !it.isFavorite) }
        }
    }

    fun rename(id: String, title: String) {
        viewModelScope.launch { repository.rename(id, title.trim().ifBlank { "بدون نام" }) }
    }

    fun updateDescription(id: String, description: String) {
        viewModelScope.launch { repository.updateDescription(id, description) }
    }

    fun deleteSelected() {
        viewModelScope.launch {
            deleteRecordingsUseCase(_selection.value.toList())
            clearSelection()
        }
    }

    fun deleteOne(id: String) {
        viewModelScope.launch { deleteRecordingsUseCase(listOf(id)) }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            var candidate: AudioFileManager.ImportCandidate? = null
            try {
                val c = fileManager.importFromUri(uri)
                candidate = c
                val decoded = decoder.decode(c.file.absolutePath)
                val id = UUID.randomUUID().toString()
                val finalized = fileManager.finalizeImport(c.file, id)
                candidate = null // moved into the archive; owned by the app now
                val now = System.currentTimeMillis()
                val recording = Recording(
                    id = id,
                    title = c.suggestedTitle,
                    filePath = finalized.absolutePath,
                    durationMs = decoded.durationMs,
                    fileSize = finalized.length(),
                    mimeType = c.format.mimeType,
                    format = c.format,
                    createdAt = now,
                    updatedAt = now,
                    bitrate = 0,
                    sampleRate = decoded.sampleRate,
                    sourceType = SourceType.IMPORTED,
                    peaks = decoded.peaks
                )
                repository.insert(recording)
                decoded.pcmFile.delete()
                _message.value = "فایل «${recording.title}» وارد آرشیو شد"
            } catch (t: Throwable) {
                // QA fix: a failed import used to leave the .importing file behind.
                runCatching { candidate?.file?.delete() }
                _message.value = "واردکردن ناموفق بود: ${t.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun requestExport(rec: Recording) {
        _pendingExportTitle.value = rec
        // Bump the nonce so repeated taps on the same recording re-open the picker.
        _exportNonce.value += 1
    }

    fun exportOne(uri: Uri) {
        val rec = _pendingExportTitle.value ?: return
        _pendingExportTitle.value = null
        _exportNonce.value = 0L
        viewModelScope.launch {
            _busy.value = true
            try {
                withContext(Dispatchers.IO) { fileManager.exportTo(rec, uri) }
                _message.value = "خروجی «${rec.title}» ذخیره شد"
            } catch (t: Throwable) {
                _message.value = "خروجی گرفتن ناموفق بود: ${t.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun exportAll(treeUri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val count = withContext(Dispatchers.IO) {
                    fileManager.exportAllToTree(treeUri, recordings.value)
                }
                _message.value = "$count فایل در پوشه انتخابی ذخیره شد"
            } catch (t: Throwable) {
                _message.value = "خروجی گروهی ناموفق بود: ${t.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun requestShare(rec: Recording) {
        _pendingShare.value = rec
    }

    fun consumePendingShare() {
        _pendingShare.value = null
    }

    fun share(rec: Recording) {
        viewModelScope.launch { _shareIntent.emit(fileManager.shareIntent(rec)) }
    }

    /** Decode once, split on exact PCM frame boundaries, and keep parts in app storage. */
    fun splitForShare(
        rec: Recording,
        segmentMinutes: Int,
        format: AudioFormat = AudioFormat.OGG,
        bitrateKbps: Int = AudioSplitManager.DEFAULT_BITRATE_KBPS
    ) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _splitProgress.value = 0f
            _splitParts.value = emptyList()
            try {
                val parts = splitManager.splitToParts(
                    rec, segmentMinutes * 60_000L, format, bitrateKbps
                ) { p -> _splitProgress.value = p }
                _splitParts.value = parts
                _message.value =
                    "فایل به ${parts.size} قطعه ${format.displayName} تقسیم شد؛ قطعات آماده انتخاب و اشتراک‌گذاری هستند"
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _message.value = "تقطیع صوت انجام نشد: ${t.message ?: "خطای نامشخص"}"
            } finally {
                _busy.value = false
                _splitProgress.value = null
            }
        }
    }

    /** Audition one generated part before sharing (tap toggles). */
    fun togglePartPreview(file: File) {
        if (_previewPath.value == file.absolutePath) {
            partPlayer?.stop()
            _previewPath.value = null
            return
        }
        val p = partPlayer ?: ExoPlayer.Builder(appContext).build().also {
            it.setAudioAttributes(
                ExoAudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            partPlayer = it
        }
        p.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
        p.prepare()
        p.play()
        _previewPath.value = file.absolutePath
    }

    fun stopPartPreview() {
        partPlayer?.stop()
        _previewPath.value = null
    }

    /** Share chosen parts as an ordered ACTION_SEND_MULTIPLE payload. */
    fun shareSplitFiles(files: List<File>) {
        val existing = files.filter { it.isFile && it.length() > 0L }
        if (existing.isEmpty()) {
            _message.value = "هیچ قطعه معتبری برای اشتراک‌گذاری انتخاب نشده است"
            return
        }
        viewModelScope.launch {
            try {
                val uris = ArrayList<Uri>(existing.size)
                existing.forEach { file ->
                    uris += FileProvider.getUriForFile(
                        appContext, "${appContext.packageName}.fileprovider", file
                    )
                }
                // MIME must match the real codec of the parts (audio/ogg for
                // Vorbis parts, audio/mpeg for MP3) — extension and content agree.
                val format = AudioFormat.fromExtension(existing.first().extension)
                    ?: AudioFormat.MP3
                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = format.mimeType
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    putExtra(Intent.EXTRA_TITLE, "AVA Studio - audio parts")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newUri(appContext.contentResolver, "AVA audio parts", uris.first()).apply {
                        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
                    }
                }
                _shareIntent.emit(intent)
            } catch (t: Throwable) {
                _message.value = "آماده‌سازی اشتراک‌گذاری قطعات ناموفق بود: ${t.message}"
            }
        }
    }

    fun consumeMessage() { _message.value = null }
}
