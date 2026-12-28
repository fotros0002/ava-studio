package com.ava.studio.feature.languages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.feature.transcription.TinyAsrModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LanguageManagerUiState(
    val modelState: TinyAsrModelManager.ModelState = TinyAsrModelManager.ModelState.NOT_DOWNLOADED,
    val recognizerBytes: Long = 0L,
    val vadBytes: Long = 0L,
    val downloading: Boolean = false,
    val downloadLabel: String = "",
    val downloadProgress: Float = 0f,
    val busyMessage: String? = null,
    val error: String? = null,
    val message: String? = null
)

/**
 * زبان‌ها و موتورهای گفتار — model manager over real states only (Issue #7 C).
 * The only language with a real offline engine today is Persian (TinyASR +
 * Silero VAD). No other language is shown as downloadable because no engine
 * supports it — fake download rows are not allowed.
 */
@HiltViewModel
class LanguagesViewModel @Inject constructor(
    private val modelManager: TinyAsrModelManager
) : ViewModel() {

    private val _state = MutableStateFlow(LanguageManagerUiState())
    val state: StateFlow<LanguageManagerUiState> = _state.asStateFlow()
    private var downloadJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        val current = modelManager.currentState()
        _state.value = _state.value.copy(
            modelState = current.state,
            recognizerBytes = current.recognizer.file.takeIf { it.isFile }?.length() ?: 0L,
            vadBytes = current.vad.file.takeIf { it.isFile }?.length() ?: 0L
        )
    }

    fun downloadModels() {
        if (_state.value.downloading) return
        downloadJob = viewModelScope.launch {
            _state.value = _state.value.copy(downloading = true, error = null)
            try {
                modelManager.ensureModels { label, fraction ->
                    _state.value = _state.value.copy(downloadLabel = label, downloadProgress = fraction)
                }
                refresh()
                _state.value = _state.value.copy(
                    downloading = false,
                    message = "مدل فارسی آماده استفاده است؛ پس از این تبدیل‌ها کاملاً آفلاین انجام می‌شود."
                )
            } catch (error: CancellationException) {
                _state.value = _state.value.copy(downloading = false, message = "دانلود لغو شد.")
                throw error
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    downloading = false,
                    error = "دانلود ناموفق بود: ${t.message}"
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun deleteModels() {
        viewModelScope.launch {
            cancelDownload()
            val deleted = modelManager.deleteModels()
            refresh()
            _state.value = _state.value.copy(
                message = "$deleted فایل مدل حذف شد؛ برای استفاده مجدد باید دوباره دانلود شود."
            )
        }
    }

    fun clearMessages() {
        _state.value = _state.value.copy(message = null, error = null)
    }
}
