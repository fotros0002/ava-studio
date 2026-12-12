package com.ava.studio.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.core.permissions.Permissions
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.BitrateOption
import com.ava.studio.domain.model.MicSource
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SampleRateOption
import com.ava.studio.domain.model.StorageStats
import com.ava.studio.domain.model.ThemeMode
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.SettingsRepository
import com.ava.studio.domain.usecase.DeleteRecordingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    recordingRepository: RecordingRepository,
    private val fileManager: AudioFileManager,
    private val deleteRecordingsUseCase: DeleteRecordingsUseCase,
    @ApplicationContext private val appContext: Context
) : ViewModel() {

    val settings: StateFlow<RecordSettings> = settingsRepository.recordSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, RecordSettings())

    val themeMode: StateFlow<ThemeMode> = settingsRepository.themeMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    val fontScale: StateFlow<Float> = settingsRepository.fontScale
        .stateIn(viewModelScope, SharingStarted.Eagerly, 1f)

    val recordings: StateFlow<List<Recording>> = recordingRepository.observeRecordings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val storage: StateFlow<StorageStats> = recordings
        .map { fileManager.storageStats(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StorageStats(0, 0, 0))

    private val _micGranted = MutableStateFlow(Permissions.hasRecordAudio(appContext))
    val micGranted: StateFlow<Boolean> = _micGranted.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun refreshMicStatus() {
        _micGranted.value = Permissions.hasRecordAudio(appContext)
    }

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    fun setFormat(format: AudioFormat) = viewModelScope.launch { settingsRepository.setFormat(format) }
    fun setBitrate(kbps: Int) = viewModelScope.launch { settingsRepository.setBitrate(kbps) }
    fun setSampleRate(hz: Int) = viewModelScope.launch { settingsRepository.setSampleRate(hz) }
    fun setMicSource(ordinal: Int) = viewModelScope.launch { settingsRepository.setMicSource(ordinal) }
    fun setNoiseReduction(enabled: Boolean) = viewModelScope.launch { settingsRepository.setNoiseReduction(enabled) }
    fun setStereo(enabled: Boolean) = viewModelScope.launch { settingsRepository.setStereo(enabled) }
    fun setFontScale(scale: Float) = viewModelScope.launch { settingsRepository.setFontScale(scale) }

    fun cleanupTemp() {
        viewModelScope.launch {
            val removed = fileManager.cleanupTempFiles(olderThanMs = 0)
            _message.value = if (removed > 0) "$removed فایل موقت پاک‌سازی شد" else "فایل موقتی برای پاک‌سازی نبود"
        }
    }

    fun exportArchive(treeUri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val count = fileManager.exportAllToTree(treeUri, recordings.value)
                _message.value = "$count فایل در پوشه انتخابی ذخیره شد"
            } catch (t: Throwable) {
                _message.value = "خروجی آرشیو ناموفق بود: ${t.message}"
            }
        }
    }

    /** Two-step confirmed total wipe. */
    fun deleteEverything() {
        viewModelScope.launch {
            deleteRecordingsUseCase(recordings.value.map { it.id })
            _message.value = "تمام داده‌های برنامه حذف شد"
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}
