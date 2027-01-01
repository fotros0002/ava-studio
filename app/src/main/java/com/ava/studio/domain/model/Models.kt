package com.ava.studio.domain.model

/** Supported output formats. MP3 is the primary/default format.
 *  OGG is import/metadata-only: the app can archive and share Ogg Opus files
 *  that were imported, but cannot record or encode to OGG itself. */
enum class AudioFormat(val extension: String, val mimeType: String, val displayName: String) {
    MP3("mp3", "audio/mpeg", "MP3"),
    WAV("wav", "audio/wav", "WAV"),
    M4A("m4a", "audio/mp4", "M4A"),
    OGG("oga", "audio/ogg", "OGG");

    companion object {
        fun fromExtension(ext: String?): AudioFormat? {
            // .opus (Opus inside Ogg) and .oga/.ogg are the same container here
            val normalized = ext?.lowercase()?.let { if (it == "opus" || it == "ogg") "oga" else it }
            return entries.firstOrNull { it.extension.equals(normalized, ignoreCase = true) }
        }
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

/** Live recording machine states exposed by the audio engine. */
sealed interface RecordingState {
    data object Idle : RecordingState
    data object Preparing : RecordingState
    data class Recording(val elapsedMs: Long) : RecordingState
    data class Paused(val elapsedMs: Long) : RecordingState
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
