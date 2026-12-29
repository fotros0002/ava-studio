package com.ava.studio.feature.languages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.feature.transcription.TinyAsrModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LanguageManagerUiState(
    val modelState: TinyAsrModelManager.ModelState = TinyAsrModelManager.ModelState.NOT_DOWNLOADED,
    val recognizerBytes: Long = 0L,
    val vadBytes: Long = 0L,
    val busyMessage: String? = null,
    val error: String? = null,
    val message: String? = null
)

/**
 * زبانها و بستههای گفتار — فقط وضعیت واقعی (Issue #7 C).
 * تنها زبان با موتور آفلاین واقعی فعلاً فارسی است؛ هیچ زبان بدون موتور
 * قابل دانلود نمایش داده نمیشود. پیشرفت دریافت (سرعت/ETA/مراحل) از
 * TinyAsrModelManager.prepState میآید — همهٔ اعداد واقعی.
 */
@HiltViewModel
class LanguagesViewModel @Inject constructor(
    private val modelManager: TinyAsrModelManager
) : ViewModel() {

    /** وضعیت زندهٔ آماده‌سازی — مستقیم از هسته (منبع واحد حقیقت). */
    val prep = modelManager.prepState

    private val _state = MutableStateFlow(LanguageManagerUiState())
    val state: StateFlow<LanguageManagerUiState> = _state.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            modelManager.prepState.collect { prepState ->
                // acknowledge the installed state the moment installation lands
                if (prepState.phase == com.ava.studio.feature.transcription.PrepPhase.READY) {
                    refresh()
                    _state.value = _state.value.copy(
                        message = "بسته‌ها آماده استفاده هستند؛ پس از این تبدیل‌ها کاملاً آفلاین انجام می‌شود."
                    )
                }
            }
        }
    }

    fun refresh() {
        val current = modelManager.currentState()
        _state.value = _state.value.copy(
            modelState = current.state,
            recognizerBytes = current.recognizer.file.takeIf { it.isFile }?.length() ?: 0L,
            vadBytes = current.vad.file.takeIf { it.isFile }?.length() ?: 0L
        )
    }

    fun startPreparation() = modelManager.prepare()
    fun pausePreparation() = modelManager.pause()
    fun resumePreparation() = modelManager.prepare()
    fun cancelPreparation() = modelManager.cancel()
    fun retryPreparation() = modelManager.prepare()

    fun deleteModels() {
        viewModelScope.launch {
            val deleted = modelManager.deleteModels()
            refresh()
            _state.value = _state.value.copy(
                message = "$deleted فایل بسته حذف شد؛ برای استفادهٔ مجدد باید دوباره دریافت شود."
            )
        }
    }

    fun clearMessages() {
        _state.value = _state.value.copy(message = null, error = null)
    }
}
