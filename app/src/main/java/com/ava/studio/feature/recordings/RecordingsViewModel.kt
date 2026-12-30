package com.ava.studio.feature.recordings

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.LibraryState
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingFilter
import com.ava.studio.domain.model.RecordingSort
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.TranscriptRepository
import com.ava.studio.domain.usecase.DeleteRecordingsUseCase
import com.ava.studio.feature.transcription.TranscriptionOrchestrator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    private val repository: RecordingRepository,
    private val transcriptRepository: TranscriptRepository,
    private val deleteRecordingsUseCase: DeleteRecordingsUseCase,
    private val fileManager: AudioFileManager,
    private val orchestrator: TranscriptionOrchestrator,
    private val decoder: AudioDecoder
) : ViewModel() {

    private val _libraryState = MutableStateFlow(LibraryState())
    val libraryState: StateFlow<LibraryState> = _libraryState.asStateFlow()

    val recordings: StateFlow<List<Recording>> = repository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** نگاشت ضبط → آخرین متن مرتبط (برای CTA تبدیل به متن/مشاهده متن). */
    val transcriptByRecording: StateFlow<Map<String, Transcript>> = transcriptRepository.observeAll()
        .map { list ->
            list.mapNotNull { t -> t.recordingId?.let { it to t } }
                .toMap()
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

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

    private val _pendingExportTitle = MutableStateFlow<Recording?>(null)
    val pendingExport: StateFlow<Recording?> = _pendingExportTitle.asStateFlow()

    fun applyLibraryState(list: List<Recording>, state: LibraryState): List<Recording> {
        val now = System.currentTimeMillis()
        val startOfDay = now / 86400000L * 86400000L
        var result = list.filter { rec ->
            val q = state.query.trim()
            val matchesQuery = q.isEmpty() ||
                rec.title.contains(q, ignoreCase = true) ||
                rec.description.contains(q, ignoreCase = true)
            val matchesFilter = when (state.filter) {
                RecordingFilter.ALL -> true
                RecordingFilter.TODAY -> rec.createdAt >= startOfDay
                RecordingFilter.WEEK -> rec.createdAt >= now - 7 * 86400000L
                RecordingFilter.MONTH -> rec.createdAt >= now - 30L * 86400000L
                RecordingFilter.BOOKMARKED -> rec.bookmarks.isNotEmpty()
                RecordingFilter.RECORDED -> rec.sourceType == SourceType.RECORDED
                RecordingFilter.IMPORTED -> rec.sourceType == SourceType.IMPORTED
                RecordingFilter.FAVORITES -> rec.isFavorite
            }
            matchesQuery && matchesFilter
        }
        result = when (state.sort) {
            RecordingSort.NEWEST -> result.sortedByDescending { it.createdAt }
            RecordingSort.OLDEST -> result.sortedBy { it.createdAt }
            RecordingSort.NAME -> result.sortedBy { it.title }
            RecordingSort.LARGEST -> result.sortedByDescending { it.fileSize }
            RecordingSort.LONGEST -> result.sortedByDescending { it.durationMs }
        }
        return result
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
            val busy = _selection.value.firstOrNull { orchestrator.isRecordingBusy(it) }
            if (busy != null) {
                _message.value = "حذف ممکن نیست: تبدیل صوت به متن برای یکی از فایل‌ها در جریان است. ابتدا آن را لغو کنید."
                return@launch
            }
            deleteRecordingsUseCase(_selection.value.toList())
            _message.value = "${_selection.value.size} فایل حذف شد"
            clearSelection()
        }
    }

    fun deleteOne(id: String) {
        viewModelScope.launch {
            if (orchestrator.isRecordingBusy(id)) {
                _message.value = "حذف ممکن نیست: تبدیل صوت به متن این فایل در جریان است. ابتدا آن را لغو کنید."
                return@launch
            }
            deleteRecordingsUseCase(listOf(id))
            _message.value = "فایل و متن مرتبط آن حذف شد"
        }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val candidate = fileManager.importFromUri(uri)
                val decoded = decoder.decode(candidate.file.absolutePath)
                val id = UUID.randomUUID().toString()
                val finalized = fileManager.finalizeImport(candidate.file, id)
                val now = System.currentTimeMillis()
                val recording = Recording(
                    id = id,
                    title = candidate.suggestedTitle,
                    filePath = finalized.absolutePath,
                    durationMs = decoded.durationMs,
                    fileSize = finalized.length(),
                    mimeType = candidate.format.mimeType,
                    format = candidate.format,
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
                _message.value = "واردکردن ناموفق بود: ${t.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun requestExport(rec: Recording) {
        _pendingExportTitle.value = rec
    }

    fun exportOne(uri: Uri) {
        val rec = _pendingExportTitle.value ?: return
        _pendingExportTitle.value = null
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

    fun share(rec: Recording) {
        viewModelScope.launch { _shareIntent.emit(fileManager.shareIntent(rec)) }
    }

    fun consumeMessage() { _message.value = null }
}
