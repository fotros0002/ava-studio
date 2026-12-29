package com.ava.studio.feature.transcription

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptSegment
import com.ava.studio.domain.model.TranscriptStatus
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.TranscriptRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import kotlin.math.max

data class TranscriptionUiState(
    val status: String = "برای شروع، یک فایل صوتی انتخاب کنید.",
    val progress: Float = 0f,
    val busy: Boolean = false,
    val transcript: String = "",
    val error: String? = null,
    /** Real engine segments with timestamps; empty until a successful run. */
    val segments: List<TranscriptSegment> = emptyList(),
    /** Set after the case is archived (recording + transcript rows created). */
    val savedTranscriptId: String? = null,
    val savedRecordingId: String? = null,
    val fileName: String? = null,
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    /** Real wall-clock inference time and real-time factor. */
    val inferenceMs: Long = 0L,
    val rtf: Float? = null,
    /** متن نمایشی برای کاربر — بدون نامهای فنی (Issue #7 §2). */
    val engineInfo: String = "تبدیل آفلاین فارسی"
)

/**
 * File-transcription orchestrator — the single shared pipeline (Issue #7 §5).
 * Two entry points, one pipeline:
 *  - SAF file: uri → cache copy → decode → 16 kHz mono stream → engine →
 *    archive (new Recording row + linked Transcript row).
 *  - Internal recording (Issue #7 §4): Room Recording → decode directly from
 *    the archived file (no re-import, no duplication) → same engine → only a
 *    Transcript row linked to the SAME recording id; original audio and
 *    metadata preserved untouched.
 */
@HiltViewModel
class TranscriptionViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: TinyAsrModelManager,
    private val decoder: AudioDecoder,
    private val recordingRepository: RecordingRepository,
    private val transcriptRepository: TranscriptRepository
) : ViewModel() {
    private val _state = MutableStateFlow(TranscriptionUiState())
    val state: StateFlow<TranscriptionUiState> = _state.asStateFlow()
    private var job: Job? = null
    private val engine = TinyAsrNative()

    private companion object {
        /** Engine revision recorded with each archived transcript (diagnostics only). */
        const val ENGINE_VERSION = "39021c5"
    }

    private sealed interface Source {
        data class Saf(val uri: Uri) : Source
        data class Archived(val recordingId: String) : Source
    }

    /** تبدیل فایل انتخاب‌شده از حافظهٔ دستگاه (SAF). */
    fun transcribe(uri: Uri) = launchPipeline(Source.Saf(uri))

    /**
     * تبدیل مستقیم یک ضبط داخلی با شناسهٔ پایدار آن — بدون دانلود/خروجی/وارد‌کردن
     * مجدد فایل؛ همان فایل آرشیوشده با همان pipeline مشترک پردازش می‌شود.
     */
    fun transcribeRecording(recordingId: String) = launchPipeline(Source.Archived(recordingId))

    private fun launchPipeline(source: Source) {
        if (_state.value.busy) return
        if (!TinyAsrNative.isAvailable) {
            _state.value = _state.value.copy(
                error = "قابلیت تبدیل در این ساخت در دسترس نیست؛ لطفاً با سازنده تماس بگیرید.",
                busy = false
            )
            return
        }
        job = viewModelScope.launch {
            _state.value = TranscriptionUiState(
                status = "آماده‌سازی…",
                busy = true,
                engineInfo = _state.value.engineInfo
            )
            var modelHandle = 0L
            var fileHandle = 0L
            var decodedFile: File? = null
            var stagedFile: File? = null // SAF cache copy (archived on success)
            val startedAt = System.currentTimeMillis()
            try {
                val models = modelManager.ensureModels { label, fraction ->
                    _state.value = _state.value.copy(
                        status = "دریافت $label",
                        progress = fraction
                    )
                }
                _state.value = _state.value.copy(
                    status = "بارگذاری بسته تشخیص گفتار…",
                    progress = 0.02f
                )

                val title: String
                val displayFileName: String?
                val displaySize: Long
                val audioToDecode: String
                when (source) {
                    is Source.Saf -> {
                        val fileMeta = queryDisplayName(source.uri)
                        stagedFile = copyUriToCache(source.uri)
                        audioToDecode = stagedFile.absolutePath
                        displayFileName = fileMeta.first
                        displaySize = fileMeta.second
                        title = fileMeta.first?.substringBeforeLast('.')
                            ?.takeIf { it.isNotBlank() }
                            ?: "تبدیل " + java.text.SimpleDateFormat(
                                "yyyy-MM-dd HH:mm", java.util.Locale.US
                            ).format(java.util.Date())
                    }
                    is Source.Archived -> {
                        val recording = recordingRepository.getRecording(source.recordingId)
                        requireNotNull(recording) { "این ضبط در آرشیو پیدا نشد." }
                        val file = File(recording.filePath)
                        require(file.isFile && file.length() > 0L) {
                            "فایل صوتی این ضبط در آرشیو در دسترس نیست."
                        }
                        audioToDecode = file.absolutePath
                        displayFileName = recording.title
                        displaySize = recording.fileSize
                        title = recording.title
                    }
                }

                val decoded = decoder.decodeForTranscription(audioToDecode)
                decodedFile = decoded.pcmFile
                require(decoded.sampleRate > 0 && decoded.channels > 0) { "مشخصات صوت معتبر نیست." }

                modelHandle = withContext(Dispatchers.Default) {
                    engine.loadModels(
                        models.recognizer.absolutePath,
                        models.vad.absolutePath,
                        max(1, Runtime.getRuntime().availableProcessors() / 2)
                    )
                }
                check(modelHandle != 0L) { "بارگذاری بسته تشخیص گفتار ناموفق بود." }
                fileHandle = engine.createFile(modelHandle, "fa", 4)
                check(fileHandle != 0L) { "ساخت نشست تبدیل ناموفق بود." }

                _state.value = _state.value.copy(
                    status = "در حال تبدیل صوت به متن…",
                    progress = 0f,
                    fileName = displayFileName,
                    fileSizeBytes = displaySize,
                    durationMs = decoded.durationMs
                )
                streamPcm(decoded.pcmFile, decoded.sampleRate, decoded.channels, fileHandle)
                engine.finish(fileHandle)
                val text = StringBuilder()
                val segments = mutableListOf<TranscriptSegment>()
                while (true) {
                    val json = engine.next(fileHandle) ?: break
                    val words = JSONArray(json)
                    for (i in 0 until words.length()) {
                        val item = words.optJSONObject(i) ?: continue
                        val word = item.optString("text")
                        if (word.isBlank()) continue
                        // Real engine timestamps (seconds) -> milliseconds
                        val startSec = item.optDouble("start", Double.NaN)
                        val endSec = item.optDouble("end", Double.NaN)
                        if (!startSec.isNaN() && !endSec.isNaN()) {
                            val startMs = (startSec * 1000).toLong().coerceAtLeast(0)
                            val endMs = (endSec * 1000).toLong().coerceAtLeast(startMs)
                            segments.add(TranscriptSegment(word, startMs, endMs))
                        }
                        if (text.isNotEmpty() && !word.startsWith("\n")) text.append(' ')
                        text.append(word)
                    }
                }
                val inferenceMs = System.currentTimeMillis() - startedAt
                val finalText = text.toString().trim()
                val durationSec = decoded.durationMs / 1000f
                val rtf = if (durationSec > 0) (inferenceMs / 1000f) / durationSec else null

                val archived: Pair<String, String> = when (source) {
                    is Source.Saf -> archiveImportedFile(
                        cacheFile = stagedFile,
                        formatExtension = displayFileName?.substringAfterLast('.'),
                        durationMs = decoded.durationMs,
                        sampleRate = decoded.sampleRate,
                        peaks = decoded.peaks,
                        rawText = finalText,
                        segments = segments,
                        suggestedTitle = title
                    )
                    is Source.Archived -> linkTranscriptToRecording(
                        recording = requireNotNull(recordingRepository.getRecording(source.recordingId)),
                        durationMs = decoded.durationMs,
                        rawText = finalText,
                        segments = segments,
                        title = title
                    )
                }

                _state.value = _state.value.copy(
                    status = "تبدیل با موفقیت پایان یافت و در آرشیو ذخیره شد.",
                    progress = 1f,
                    busy = false,
                    transcript = finalText,
                    segments = segments,
                    savedTranscriptId = archived.first,
                    savedRecordingId = archived.second,
                    inferenceMs = inferenceMs,
                    rtf = rtf,
                    error = null
                )
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.value = _state.value.copy(
                    status = "تبدیل انجام نشد.",
                    busy = false,
                    error = friendlyError(error)
                )
            } finally {
                if (fileHandle != 0L) runCatching { engine.freeFile(fileHandle) }
                if (modelHandle != 0L) runCatching { engine.freeModels(modelHandle) }
                decodedFile?.delete()
                // SAF cache file was moved into the archive on success; delete only on failure
                if (_state.value.savedRecordingId == null) stagedFile?.delete()
            }
        }
    }

    private fun friendlyError(error: Throwable): String {
        val safe = "فایل و متن‌های شما امن هستند."
        val message = error.message ?: "خطای نامشخص"
        return when {
            message.contains("فضای ذخیره") -> "$message $safe"
            message.contains("دریافت") || message.contains("سرور") || message.contains("اتصال") ->
                "$message. اتصال اینترنت را بررسی کنید و دوباره تلاش کنید؛ $safe"
            else -> "تبدیل انجام نشد: $message. $safe"
        }
    }

    /**
     * SAF path: imports the audio into the archive (new Recording row) and
     * stores the linked immutable transcript.
     */
    private suspend fun archiveImportedFile(
        cacheFile: File?,
        formatExtension: String?,
        durationMs: Long,
        sampleRate: Int,
        peaks: List<Float>,
        rawText: String,
        segments: List<TranscriptSegment>,
        suggestedTitle: String
    ): Pair<String, String> {
        if (cacheFile == null || !cacheFile.exists()) return Pair("", "")
        val id = java.util.UUID.randomUUID().toString()
        val ext = (formatExtension ?: "mp3").lowercase().take(5)
        val archiveDir = File(context.filesDir, "recordings").apply { mkdirs() }
        val target = File(archiveDir, "$id.$ext")
        if (!cacheFile.renameTo(target)) {
            cacheFile.copyTo(target, overwrite = true)
            cacheFile.delete()
        }
        val checksum = sha256(target)
        val now = System.currentTimeMillis()
        val recording = Recording(
            id = id,
            title = suggestedTitle,
            filePath = target.absolutePath,
            durationMs = durationMs,
            fileSize = target.length(),
            mimeType = com.ava.studio.domain.model.AudioFormat.fromExtension(ext)?.mimeType ?: "audio/*",
            format = com.ava.studio.domain.model.AudioFormat.fromExtension(ext)
                ?: com.ava.studio.domain.model.AudioFormat.MP3,
            createdAt = now,
            updatedAt = now,
            bitrate = 0,
            sampleRate = sampleRate,
            sourceType = SourceType.IMPORTED,
            peaks = peaks
        )
        recordingRepository.insert(recording)
        val transcriptId = insertTranscript(recording = recording, rawText = rawText, segments = segments, checksum = checksum)
        return Pair(transcriptId, id)
    }

    /**
     * Internal-recording path: links a new immutable transcript to the SAME
     * archived recording. No file duplication, no metadata rewrite (Issue #7 §4).
     */
    private suspend fun linkTranscriptToRecording(
        recording: Recording,
        durationMs: Long,
        rawText: String,
        segments: List<TranscriptSegment>,
        title: String
    ): Pair<String, String> {
        val checksum = sha256(File(recording.filePath))
        val transcriptId = insertTranscript(
            recording = recording.copy(durationMs = durationMs),
            rawText = rawText,
            segments = segments,
            checksum = checksum,
            title = title
        )
        return Pair(transcriptId, recording.id)
    }

    private suspend fun insertTranscript(
        recording: Recording,
        rawText: String,
        segments: List<TranscriptSegment>,
        checksum: String?,
        title: String = recording.title
    ): String {
        val transcriptId = java.util.UUID.randomUUID().toString()
        transcriptRepository.insert(
            Transcript(
                id = transcriptId,
                title = title,
                recordingId = recording.id,
                audioPath = recording.filePath,
                audioDurationMs = recording.durationMs,
                audioSizeBytes = recording.fileSize,
                language = "fa",
                engine = "TinyASR",
                engineVersion = ENGINE_VERSION,
                rawText = rawText,
                editedText = "",
                segments = segments,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                status = if (rawText.isBlank()) TranscriptStatus.FAILED else TranscriptStatus.READY,
                audioChecksum = checksum
            )
        )
        return transcriptId
    }

    private suspend fun queryDisplayName(uri: Uri): Pair<String?, Long> =
        withContext(Dispatchers.IO) {
            var name: String? = null
            var size = 0L
            runCatching {
                context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val ni = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0) name = cursor.getString(ni)
                        if (si >= 0 && !cursor.isNull(si)) size = cursor.getLong(si)
                    }
                }
            }
            if (size == 0L) size = runCatching { context.contentResolver.openInputStream(uri)?.available()?.toLong() ?: 0L }.getOrDefault(0L)
            Pair(name, size)
        }

    private fun sha256(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = _state.value.copy(busy = false, status = "عملیات لغو شد.")
    }

    fun clearTranscript() {
        _state.value = _state.value.copy(
            transcript = "",
            error = null,
            segments = emptyList(),
            savedTranscriptId = null,
            savedRecordingId = null,
            rtf = null,
            inferenceMs = 0
        )
    }

    fun clearError() {
        if (_state.value.error != null) {
            _state.value = _state.value.copy(error = null)
        }
    }

    private suspend fun copyUriToCache(uri: Uri): File = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "transcribe_${System.currentTimeMillis()}.audio")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "خواندن فایل انتخاب‌شده ممکن نیست." }
            FileOutputStream(file).use { output -> input.copyTo(output) }
        }
        file
    }

    private suspend fun streamPcm(file: File, sampleRate: Int, channels: Int, handle: Long) =
        withContext(Dispatchers.IO) {
            require(sampleRate >= 16_000 && sampleRate <= 192_000) { "نرخ نمونه‌برداری پشتیبانی نمی‌شود." }
            val frameBytes = channels * 2
            val frame = ByteArray(frameBytes)
            val batch = FloatArray(8_000)
            var batchSize = 0
            var phase = 0L
            var frames = 0L
            BufferedInputStream(FileInputStream(file), 64 * 1024).use { input ->
                while (true) {
                    var offset = 0
                    while (offset < frameBytes) {
                        val read = input.read(frame, offset, frameBytes - offset)
                        if (read < 0) break
                        offset += read
                    }
                    if (offset == 0) break
                    require(offset == frameBytes) { "داده PCM ناقص است." }
                    var sum = 0f
                    for (channel in 0 until channels) {
                        val index = channel * 2
                        val sample = ((frame[index + 1].toInt() shl 8) or (frame[index].toInt() and 0xff)).toShort()
                        sum += sample / 32768f
                    }
                    val mono = sum / channels
                    phase += 16_000L
                    while (phase >= sampleRate) {
                        if (batchSize == batch.size) {
                            engine.push(handle, batch.copyOf(batchSize))
                            batchSize = 0
                        }
                        batch[batchSize++] = mono
                        phase -= sampleRate
                    }
                    frames++
                    if (frames % (sampleRate * 5L) == 0L) {
                        val totalBytes = file.length().toDouble()
                        val fraction: Double = if (totalBytes <= 0.0) 0.0
                            else (frames * frameBytes / totalBytes).coerceIn(0.0, 1.0)
                        _state.value = _state.value.copy(progress = fraction.toFloat())
                    }
                }
            }
            if (batchSize > 0) engine.push(handle, batch.copyOf(batchSize))
        }

    override fun onCleared() {
        cancel()
        super.onCleared()
    }
}
