package com.ava.studio.feature.transcripts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptSort
import com.ava.studio.domain.repository.TranscriptRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TranscriptsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val sort: TranscriptSort = TranscriptSort.NEWEST,
    val items: List<Transcript> = emptyList(),
    val selection: Set<String> = emptySet(),
    val selectionMode: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

/** آرشیو متون — Room-backed text archive with real search over raw+edited text. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class TranscriptsViewModel @Inject constructor(
    private val repository: TranscriptRepository
) : ViewModel() {

    private val _state = MutableStateFlow(TranscriptsUiState())
    val state: StateFlow<TranscriptsUiState> = _state.asStateFlow()
    private val queryFlow = MutableStateFlow("")
    private val sortFlow = MutableStateFlow(TranscriptSort.NEWEST)
    private val refreshTick = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            combine(
                queryFlow.debounce(250),
                sortFlow,
                refreshTick
            ) { query, sort, _ -> query to sort }
                .flatMapLatest { (query, sort) ->
                    repository.observeTranscripts(query, sort)
                }
                .collect { items ->
                    _state.value = _state.value.copy(loading = false, items = items)
                }
        }
    }

    fun setQuery(query: String) {
        _state.value = _state.value.copy(query = query)
        queryFlow.value = query
    }

    fun setSort(sort: TranscriptSort) {
        _state.value = _state.value.copy(sort = sort)
        sortFlow.value = sort
    }

    fun toggleSelection(id: String) {
        val selection = _state.value.selection.toMutableSet()
        if (!selection.add(id)) selection.remove(id)
        _state.value = _state.value.copy(
            selection = selection,
            selectionMode = selection.isNotEmpty()
        )
    }

    fun clearSelection() {
        _state.value = _state.value.copy(selection = emptySet(), selectionMode = false)
    }

    /**
     * Deletes the SELECTED TEXT RECORDS ONLY. Audio files and their recording
     * rows stay untouched unless the user deletes them separately in the audio
     * archive (Issue #7 D: separate confirmation, transparent retention).
     */
    fun deleteSelected() {
        val ids = _state.value.selection.toList()
        viewModelScope.launch {
            try {
                repository.deleteAll(ids)
                clearSelection()
                _state.value = _state.value.copy(
                    message = "${ids.size} پرونده متن حذف شد؛ فایل‌های صوتی در آرشیو صوت باقی ماندند."
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(error = "حذف ناموفق بود: ${t.message}")
            }
        }
    }

    fun deleteOne(id: String) {
        viewModelScope.launch {
            try {
                repository.deleteAll(listOf(id))
                _state.value = _state.value.copy(
                    message = "پرونده متن حذف شد؛ فایل صوتی در آرشیو صوت باقی ماند."
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(error = "حذف ناموفق بود: ${t.message}")
            }
        }
    }

    fun clearMessages() {
        _state.value = _state.value.copy(message = null, error = null)
    }
}
