package com.ava.studio.feature.transcription

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shared pre-flight controller for the speech-to-text readiness gate
 * (Issue #7 §1): one source of truth for «آیا بسته‌ها آمادهاند؟» used by the
 * file-transcription screen, live dictation and the language manager.
 */
@HiltViewModel
class ModelPrepViewModel @Inject constructor(
    private val modelManager: TinyAsrModelManager
) : ViewModel() {

    /** زندهٔ وضعیت آماده‌سازی (فازها، بایتها، سرعت، ETA واقعی). */
    val prep: StateFlow<PrepState> = modelManager.prepState

    private val ready = MutableStateFlow(modelManager.isReady())

    /** آیا بسته‌ها نصب و معتبرند؟ پس از نصب موفق true می‌شود و جریان ادامه می‌یابد. */
    val isReady: StateFlow<Boolean> = ready.asStateFlow()

    init {
        viewModelScope.launch {
            modelManager.prepState.collect { state ->
                if (state.phase == PrepPhase.READY) ready.value = true
            }
        }
    }

    fun refreshReadiness() {
        ready.value = modelManager.isReady()
    }

    /** شروع دریافت و نصب بسته‌ها (ترتیب وابستگی‌ها: بستهٔ گفتار، سپس تشخیص لحظه‌ها). */
    fun startPreparation() = modelManager.prepare()

    /** توقف واقعی — فایل نیمه‌کاره نگه داشته می‌شود. */
    fun pausePreparation() = modelManager.pause()

    /** ادامهٔ واقعی از همان‌جای دانلود (HTTP Range؛ اگر پشتیبانی نشد از صفر). */
    fun resumePreparation() = modelManager.prepare()

    /** لغو — فایل ناقص حذف می‌شود و هرگز نصب‌شده تلقی نمی‌شود. */
    fun cancelPreparation() = modelManager.cancel()

    /** تلاش مجدد پس از خطا. */
    fun retryPreparation() = modelManager.prepare()
}
