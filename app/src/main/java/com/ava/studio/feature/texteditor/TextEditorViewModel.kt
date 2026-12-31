package com.ava.studio.feature.texteditor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.repository.TranscriptRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TextEditorUiState(
    val loading: Boolean = true,
    val transcript: Transcript? = null,
    /** What the user is editing right now (edited copy; falls back to raw). */
    val text: String = "",
    val dirty: Boolean = false,
    val saving: Boolean = false,
    val savedAtMs: Long? = null,
    val error: String? = null,
    /** Search-in-text state. */
    val searchQuery: String = "",
    val searchMatches: Int = 0,
    /** Playback sync (only when real timestamps exist). */
    val seekRequestMs: Long? = null
)

/**
 * Persian RTL transcript editor. Keeps the immutable engine [Transcript.rawText]
 * untouched and saves user edits into [Transcript.editedText] with debounced
 * autosave, so a crash never loses a transcript (Issue #7 D/E).
 */
@HiltViewModel
class TextEditorViewModel @Inject constructor(
    private val repository: TranscriptRepository
) : ViewModel() {

    private val _state = MutableStateFlow(TextEditorUiState())
    val state: StateFlow<TextEditorUiState> = _state.asStateFlow()

    private var transcriptId: String? = null
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var autosaveJob: Job? = null

    fun load(id: String) {
        if (transcriptId == id && _state.value.transcript != null) return
        transcriptId = id
        _state.value = TextEditorUiState(loading = true)
        viewModelScope.launch {
            try {
                val transcript = repository.getTranscript(id)
                if (transcript == null) {
                    _state.value = TextEditorUiState(
                        loading = false,
                        error = "پرونده متن یافت نشد."
                    )
                } else {
                    _state.value = TextEditorUiState(
                        loading = false,
                        transcript = transcript,
                        text = transcript.displayText
                    )
                    recountMatches()
                }
            } catch (t: Throwable) {
                _state.value = TextEditorUiState(loading = false, error = t.message ?: "خطای نامشخص")
            }
        }
    }

    fun onTextChange(newText: String) {
        val current = _state.value
        if (newText == current.text) return
        undoStack.addLast(current.text)
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        _state.value = current.copy(text = newText, dirty = true)
        recountMatches()
        scheduleAutosave()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_state.value.text)
        _state.value = _state.value.copy(text = previous, dirty = true)
        recountMatches()
        scheduleAutosave()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_state.value.text)
        _state.value = _state.value.copy(text = next, dirty = true)
        recountMatches()
        scheduleAutosave()
    }

    fun setSearchQuery(query: String) {
        _state.value = _state.value.copy(searchQuery = query)
        recountMatches()
    }

    fun requestSeek(ms: Long) {
        _state.value = _state.value.copy(seekRequestMs = ms)
    }

    fun consumeSeekRequest() {
        _state.value = _state.value.copy(seekRequestMs = null)
    }

    fun saveNow() {
        val id = transcriptId ?: return
        val text = _state.value.text
        viewModelScope.launch {
            _state.value = _state.value.copy(saving = true)
            try {
                repository.updateEditedText(id, text)
                val updated = repository.getTranscript(id)
                _state.value = _state.value.copy(
                    saving = false,
                    dirty = false,
                    savedAtMs = System.currentTimeMillis(),
                    transcript = updated ?: _state.value.transcript
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(saving = false, error = "ذخیره ناموفق بود: ${t.message}")
            }
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(1_200)
            if (_state.value.dirty) saveNow()
        }
    }

    private fun recountMatches() {
        val query = _state.value.searchQuery.trim()
        val value = if (query.isEmpty()) 0 else {
            val text = _state.value.text
            var count = 0
            var index = text.indexOf(query)
            while (index >= 0) {
                count++
                index = text.indexOf(query, index + query.length)
            }
            count
        }
        _state.value = _state.value.copy(searchMatches = value)
    }

    override fun onCleared() {
        if (_state.value.dirty) {
            // Persist synchronously best-effort on destroy; repository is Room-backed.
            val id = transcriptId
            val text = _state.value.text
            if (id != null) {
                kotlinx.coroutines.runBlocking { runCatching { repository.updateEditedText(id, text) } }
            }
        }
        super.onCleared()
    }
}
