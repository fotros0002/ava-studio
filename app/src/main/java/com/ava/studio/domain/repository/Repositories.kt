package com.ava.studio.domain.repository

import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.ThemeMode
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptSegment
import com.ava.studio.domain.model.TranscriptStatus
import com.ava.studio.domain.model.TranscriptSort
import kotlinx.coroutines.flow.Flow

/** Contract for the recordings archive (Room-backed). */
interface RecordingRepository {
    fun observeRecordings(): Flow<List<Recording>>
    suspend fun getRecording(id: String): Recording?
    suspend fun insert(recording: Recording)
    suspend fun update(recording: Recording)
    suspend fun deleteAll(ids: List<String>)
    suspend fun rename(id: String, title: String)
    suspend fun updateDescription(id: String, description: String)
    suspend fun setFavorite(id: String, favorite: Boolean)

    fun observeBookmarks(recordingId: String): Flow<List<Bookmark>>
    suspend fun addBookmark(bookmark: Bookmark)
    suspend fun updateBookmark(bookmark: Bookmark)
    suspend fun deleteBookmark(bookmarkId: String)
    suspend fun bookmarksOf(recordingId: String): List<Bookmark>
}

/** Contract for persisted user settings (DataStore-backed). */
interface SettingsRepository {
    val recordSettings: Flow<RecordSettings>
    val themeMode: Flow<ThemeMode>
    val defaultFormat: Flow<AudioFormat>
    val fontScale: Flow<Float>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setFormat(format: AudioFormat)
    suspend fun setBitrate(kbps: Int)
    suspend fun setSampleRate(hz: Int)
    suspend fun setMicSource(sourceOrdinal: Int)
    suspend fun setNoiseReduction(enabled: Boolean)
    suspend fun setStereo(enabled: Boolean)
    suspend fun setFontScale(scale: Float)
}

/** Contract for the transcript archive (Room-backed). */
interface TranscriptRepository {
    fun observeTranscripts(query: String, sort: TranscriptSort): Flow<List<Transcript>>
    /** Newest transcript linked to a recording (for «مشاهده/ویرایش متن» CTAها). */
    fun observeLatestForRecording(recordingId: String): Flow<Transcript?>
    suspend fun latestForRecording(recordingId: String): Transcript?
    /** همهٔ متنها برای نگاشت ضبط→متن در فهرست ضبطها. */
    fun observeAll(): Flow<List<Transcript>>
    suspend fun getTranscript(id: String): Transcript?
    suspend fun insert(transcript: Transcript)
    /** ذخیرهٔ تدریجی/نهایی خروجی موتور (raw + segments + status) توسط پایپ‌لاین تبدیل. */
    suspend fun updateTranscriptionResult(
        id: String,
        rawText: String,
        segments: List<TranscriptSegment>,
        status: TranscriptStatus
    )
    suspend fun updateEditedText(id: String, text: String)
    /** فقط تغییر وضعیت (متن/قطعات دست‌نخورده). */
    suspend fun updateStatus(id: String, status: TranscriptStatus)
    suspend fun updateTitle(id: String, title: String)
    suspend fun updateTags(id: String, tags: List<String>)
    suspend fun deleteAll(ids: List<String>)
    /** شناسهٔ متنهای مرتبط با یک ضبط (پاک‌سازی بدون رکورد یتیم). */
    suspend fun idsForRecording(recordingId: String): List<String>
    /** حذف همهٔ متنهای مرتبط با یک ضبط. */
    suspend fun deleteForRecording(recordingId: String)
    suspend fun count(): Int
}
