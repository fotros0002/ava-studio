package com.ava.studio.domain.model

/**
 * A transcribed speech case stored in the archive. Every successful
 * transcription (live or file) produces one [Transcript] that keeps the
 * immutable engine output ([rawText]) separate from the user's editable
 * copy ([editedText]), so edits never destroy the original result.
 */
data class Transcript(
    val id: String,
    val title: String,
    /** Archive recording this transcript belongs to; null when the audio file is gone. */
    val recordingId: String?,
    /** Stable path of the audio inside app storage; null when unavailable. */
    val audioPath: String?,
    val audioDurationMs: Long,
    val audioSizeBytes: Long,
    val language: String,
    val engine: String,
    val engineVersion: String,
    /** Immutable engine output. Never shown as user-editable. */
    val rawText: String,
    /** User-edited text, independent from [rawText]. Blank until first edit. */
    val editedText: String,
    /** Real word timestamps produced by the engine; empty when none exist. */
    val segments: List<TranscriptSegment>,
    val createdAt: Long,
    val updatedAt: Long,
    val tags: List<String> = emptyList(),
    val status: TranscriptStatus = TranscriptStatus.READY,
    val audioChecksum: String? = null
) {
    /** The text the user sees and exports: edited copy when present, raw otherwise. */
    val displayText: String get() = editedText.ifBlank { rawText }

    val hasTimestamps: Boolean get() = segments.isNotEmpty()
}

/** One engine segment/word with real timestamps (seconds reported by TinyASR). */
data class TranscriptSegment(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

enum class TranscriptStatus(val displayName: String) {
    PENDING("در صف پردازش"),
    PROCESSING("در حال پردازش"),
    READY("آماده"),
    /** پردازش نیمه‌کاره متوقف شده؛ متن بخشهای تکمیل‌شده حفظ شده و قابل ادامه است. */
    STOPPED("متوقف‌شده"),
    FAILED("ناموفق")
}

enum class TranscriptSort(val displayName: String) {
    NEWEST("جدیدترین"),
    OLDEST("قدیمی‌ترین"),
    TITLE("عنوان"),
    LONGEST_AUDIO("طولانی‌ترین صوت")
}

/** Export formats for transcripts with the exact MIME types Android expects. */
enum class TranscriptExportFormat(
    val extension: String,
    val mimeType: String,
    val displayName: String
) {
    TXT("txt", "text/plain", "متن ساده"),
    MD("md", "text/markdown", "مارک‌داون"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "ورد DOCX");

    companion object {
        fun fromExtension(ext: String?): TranscriptExportFormat? =
            entries.firstOrNull { it.extension.equals(ext?.lowercase(), ignoreCase = true) }
    }
}
