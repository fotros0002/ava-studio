package com.ava.studio.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.BitrateOption
import com.ava.studio.domain.model.MicSource
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.SampleRateOption
import com.ava.studio.domain.model.ThemeMode
import com.ava.studio.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.avaDataStore by preferencesDataStore(name = "ava_settings")

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsRepository {

    private object Keys {
        val THEME = intPreferencesKey("theme_mode")
        val FORMAT = intPreferencesKey("audio_format")
        val BITRATE = intPreferencesKey("bitrate_kbps")
        val SAMPLE_RATE = intPreferencesKey("sample_rate_hz")
        val MIC_SOURCE = intPreferencesKey("mic_source")
        val NOISE_REDUCTION = booleanPreferencesKey("noise_reduction")
        val STEREO = booleanPreferencesKey("stereo")
        val FONT_SCALE = floatPreferencesKey("font_scale")
    }

    override val recordSettings: Flow<RecordSettings> =
        context.avaDataStore.data.map { p ->
            RecordSettings(
                format = runCatching { AudioFormat.entries[p[Keys.FORMAT] ?: 0] }
                    .getOrDefault(AudioFormat.MP3),
                bitrate = BitrateOption.entries.firstOrNull { it.kbps == p[Keys.BITRATE] }
                    ?: BitrateOption.DEFAULT,
                sampleRate = SampleRateOption.entries.firstOrNull { it.hz == p[Keys.SAMPLE_RATE] }
                    ?: SampleRateOption.DEFAULT,
                micSource = MicSource.entries.getOrNull(p[Keys.MIC_SOURCE] ?: 0) ?: MicSource.AUTO,
                noiseReduction = p[Keys.NOISE_REDUCTION] ?: true,
                stereo = p[Keys.STEREO] ?: false
            )
        }

    override val themeMode: Flow<ThemeMode> = context.avaDataStore.data.map { p ->
        runCatching { ThemeMode.entries[p[Keys.THEME] ?: 0] }.getOrDefault(ThemeMode.SYSTEM)
    }

    override val defaultFormat: Flow<AudioFormat> =
        recordSettings.map { it.format }

    override val fontScale: Flow<Float> = context.avaDataStore.data.map { p ->
        (p[Keys.FONT_SCALE] ?: 1f).coerceIn(0.85f, 1.3f)
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.avaDataStore.edit { it[Keys.THEME] = mode.ordinal }
    }

    override suspend fun setFormat(format: AudioFormat) {
        context.avaDataStore.edit { it[Keys.FORMAT] = format.ordinal }
    }

    override suspend fun setBitrate(kbps: Int) {
        context.avaDataStore.edit { it[Keys.BITRATE] = kbps }
    }

    override suspend fun setSampleRate(hz: Int) {
        context.avaDataStore.edit { it[Keys.SAMPLE_RATE] = hz }
    }

    override suspend fun setMicSource(sourceOrdinal: Int) {
        context.avaDataStore.edit { it[Keys.MIC_SOURCE] = sourceOrdinal }
    }

    override suspend fun setNoiseReduction(enabled: Boolean) {
        context.avaDataStore.edit { it[Keys.NOISE_REDUCTION] = enabled }
    }

    override suspend fun setStereo(enabled: Boolean) {
        context.avaDataStore.edit { it[Keys.STEREO] = enabled }
    }

    override suspend fun setFontScale(scale: Float) {
        context.avaDataStore.edit { it[Keys.FONT_SCALE] = scale.coerceIn(0.85f, 1.3f) }
    }
}
