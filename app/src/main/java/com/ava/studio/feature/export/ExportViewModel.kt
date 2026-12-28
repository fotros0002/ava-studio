package com.ava.studio.feature.export

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.data.files.TranscriptExporter
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptExportFormat
import com.ava.studio.domain.repository.TranscriptRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class ExportUiState(
    val loading: Boolean = true,
    val transcript: Transcript? = null,
    val format: TranscriptExportFormat = TranscriptExportFormat.MD,
    val includeMetadata: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

/**
 * خروجی و اشتراک‌گذاری — TXT / Markdown / DOCX export through SAF,
 * plus Android sharesheet intents for text, file and audio+text bundle.
 */
@HiltViewModel
class ExportViewModel @Inject constructor(
    private val repository: TranscriptRepository,
    private val exporter: TranscriptExporter
) : ViewModel() {

    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    /** One-shot share intent channel consumed by the UI. */
    private val _shareIntent = MutableStateFlow<Intent?>(null)
    val shareIntent: StateFlow<Intent?> = _shareIntent.asStateFlow()

    fun load(transcriptId: String) {
        _state.value = ExportUiState(loading = true)
        viewModelScope.launch {
            val transcript = repository.getTranscript(transcriptId)
            _state.value = ExportUiState(
                loading = false,
                transcript = transcript,
                error = if (transcript == null) "پرونده متن یافت نشد." else null
            )
        }
    }

    fun setFormat(format: TranscriptExportFormat) {
        _state.value = _state.value.copy(format = format)
    }

    fun setIncludeMetadata(include: Boolean) {
        _state.value = _state.value.copy(includeMetadata = include)
    }

    fun exportTo(uri: Uri) {
        val transcript = _state.value.transcript ?: return
        val format = _state.value.format
        val includeMeta = _state.value.includeMetadata
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            try {
                withContext(Dispatchers.IO) {
                    exporter.exportTo(uri, transcript, format, includeMeta)
                }
                _state.value = _state.value.copy(
                    busy = false,
                    message = "خروجی ${format.displayName} ذخیره و اعتبارسنجی شد."
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    busy = false,
                    error = "ذخیره خروجی ناموفق بود: ${t.message}"
                )
            }
        }
    }

    fun shareText() {
        val transcript = _state.value.transcript ?: return
        _shareIntent.value = exporter.shareTextIntent(transcript)
    }

    fun shareFile() {
        val transcript = _state.value.transcript ?: return
        val format = _state.value.format
        viewModelScope.launch {
            try {
                val intent = withContext(Dispatchers.IO) {
                    exporter.shareFileIntent(transcript, format)
                }
                _shareIntent.value = intent
            } catch (t: Throwable) {
                _state.value = _state.value.copy(error = "اشتراک‌گذاری فایل ممکن نشد: ${t.message}")
            }
        }
    }

    fun shareBundle() {
        val transcript = _state.value.transcript ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            try {
                val intent = withContext(Dispatchers.IO) {
                    val audio = transcript.audioPath?.let { File(it).takeIf(File::exists) }
                    exporter.shareBundleIntent(transcript, audio)
                }
                _state.value = _state.value.copy(busy = false)
                _shareIntent.value = intent
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    busy = false,
                    error = "ساخت بسته صوت و متن ناموفق بود: ${t.message}"
                )
            }
        }
    }

    fun consumeShareIntent() {
        _shareIntent.value = null
    }

    fun clearMessages() {
        _state.value = _state.value.copy(message = null, error = null)
    }
}
