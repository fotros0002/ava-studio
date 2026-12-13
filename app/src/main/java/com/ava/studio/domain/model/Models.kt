package com.ava.studio.domain.model

/**
 * Supported output formats.
 * IMPORTANT: keep OGG last — SettingsDataStore persists the format by ordinal
 * index and existing installations would otherwise misread their saved choice.
 * OGG/Vorbis is a first-class format backed by the real vendored libvorbis
 * engine (libava_ogg.so) — not a renamed MP3.
 */
enum class AudioFormat(val extension: String, val mimeType: String, val displayName: String) {
    MP3("mp3", "audio/mpeg", "MP3"),
    WAV("wav", "audio/wav", "WAV"),
    M4A("m4a", "audio/mp4", "M4A"),
    OGG("ogg", "audio/ogg", "OGG");

    companion object {
        fun fromExtension(ext: String?): AudioFormat? =
            entries.firstOrNull { it.extension.equals(ext?.lowercase(), ignoreCase = true) }
    }
}

enum class SourceType(val displayName: String) {
    RECORDED("ضبط‌شده"),
    IMPORTED("واردشده"),
    EDITED("ویرایش‌شده")
}

enum class ThemeMode(val displayName: String) {
    SYSTEM("حالت سیستم"),
    LIGHT("روشن"),
    DARK("تاریک")
}

enum class BitrateOption(val kbps: Int, val displayName: String) {
    B128(128, "128 kbps"),
    B192(192, "192 kbps"),
    B320(320, "320 kbps");

    companion object {
        val DEFAULT = B192
    }
}

enum class SampleRateOption(val hz: Int, val displayName: String) {
    SR_44100(44100, "44.1 kHz"),
    SR_48000(48000, "48 kHz");

    companion object {
        val DEFAULT = SR_48000
    }
}

enum class MicSource(val source: Int, val displayName: String) {
    AUTO(android.media.MediaRecorder.AudioSource.DEFAULT, "خودکار"),
    MIC(android.media.MediaRecorder.AudioSource.MIC, "میکروفون دستگاه"),
    VOICE_RECOGNITION(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, "تشخیص گفتار"),
    UNPROCESSED(android.media.MediaRecorder.AudioSource.UNPROCESSED, "بدون پردازش")
}

data class RecordSettings(
    val format: AudioFormat = AudioFormat.MP3,
    val bitrate: BitrateOption = BitrateOption.DEFAULT,
    val sampleRate: SampleRateOption = SampleRateOption.DEFAULT,
    val micSource: MicSource = MicSource.AUTO,
    val noiseReduction: Boolean = true,
    val stereo: Boolean = false
)

/** A stored audio file with its metadata. Files live on disk, metadata in Room. */
data class Recording(
    val id: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val fileSize: Long,
    val mimeType: String,
    val format: AudioFormat,
    val createdAt: Long,
    val updatedAt: Long,
    val bitrate: Int,
    val sampleRate: Int,
    val description: String = "",
    val isFavorite: Boolean = false,
    val sourceType: SourceType,
    val originalRecordingId: String? = null,
    val peaks: List<Float> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList()
)

data class Bookmark(
    val id: String,
    val recordingId: String,
    val title: String,
    val timeMs: Long,
    val description: String = "",
    val colorArgb: Long = 0xFF16D9E7,
    val createdAt: Long = System.currentTimeMillis()
)

/** A lightweight bookmark marker captured during an ongoing recording. */
data class BookmarkMark(
    val timeMs: Long,
    val title: String = "نشانک",
    val colorArgb: Long = 0xFF16D9E7
)

enum class RecordingFilter(val displayName: String) {
    ALL("همه"),
    TODAY("امروز"),
    WEEK("این هفته"),
    MONTH("این ماه"),
    BOOKMARKED("نشانک‌دار"),
    RECORDED("ضبط‌شده"),
    IMPORTED("واردشده"),
    FAVORITES("علاقه‌مندی‌ها")
}

enum class RecordingSort(val displayName: String) {
    NEWEST("جدیدترین"),
    OLDEST("قدیمی‌ترین"),
    NAME("نام"),
    LARGEST("بیشترین حجم"),
    LONGEST("طولانی‌ترین")
}

data class LibraryState(
    val query: String = "",
    val filter: RecordingFilter = RecordingFilter.ALL,
    val sort: RecordingSort = RecordingSort.NEWEST,
    val gridMode: Boolean = false
)

/**
 * Pure search/filter/sort pipeline of the recordings library.
 * Extracted from the ViewModel so it is unit-testable without Android deps.
 */
object LibraryOps {

    fun apply(list: List<Recording>, state: LibraryState, nowMs: Long = System.currentTimeMillis()): List<Recording> {
        val startOfDay = localStartOfDay(nowMs)
        var result = list.filter { rec ->
            val q = state.query.trim()
            val matchesQuery = q.isEmpty() ||
                rec.title.contains(q, ignoreCase = true) ||
                rec.description.contains(q, ignoreCase = true)
            val matchesFilter = when (state.filter) {
                RecordingFilter.ALL -> true
                RecordingFilter.TODAY -> rec.createdAt >= startOfDay
                RecordingFilter.WEEK -> rec.createdAt >= nowMs - 7 * 86400000L
                RecordingFilter.MONTH -> rec.createdAt >= nowMs - 30L * 86400000L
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

    /** Start of the current day in the device's local timezone (not UTC). */
    fun localStartOfDay(nowMs: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}

/**
 * Live recording machine states exposed by the audio engine.
 *
 * Full state machine (see RecordStateMachine for the transition table):
 * IDLE -> PREPARING -> RECORDING <-> PAUSED -> STOPPING -> IDLE (+ lastStopped payload)
 * RECORDING/PAUSED also go to IDLE via cancel() or a fatal engine error.
 */
sealed interface RecordingState {
    data object Idle : RecordingState
    data object Preparing : RecordingState
    data class Recording(val elapsedMs: Long) : RecordingState
    data class Paused(val elapsedMs: Long) : RecordingState

    /** Finalizing the encoded file after the user pressed stop (UI must lock controls). */
    data class Stopping(val elapsedMs: Long) : RecordingState
}

/** Result payload after a recording is stopped, before the user confirms saving. */
data class StoppedRecording(
    val tempPath: String,
    val suggestedTitle: String,
    val durationMs: Long,
    val fileSize: Long,
    val format: AudioFormat,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val peaks: List<Float>,
    val bookmarks: List<BookmarkMark>
)

data class StorageStats(
    val totalFiles: Int,
    val usedBytes: Long,
    val freeBytes: Long
)
