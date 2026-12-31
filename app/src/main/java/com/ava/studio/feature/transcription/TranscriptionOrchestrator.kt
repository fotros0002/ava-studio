package com.ava.studio.feature.transcription

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.data.billing.BillingOutcome
import com.ava.studio.data.billing.GateDecision
import com.ava.studio.data.billing.TranscriptionBillingManager
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptSegment
import com.ava.studio.domain.model.TranscriptStatus
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.TranscriptRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * The single transcription pipeline for every file-based path (Issue: unified
 * architecture): SAF import, archived recording, internal recording, and the
 * interrupted-task resume all run through [runPipeline].
 *
 * Root cause of the «۹۰ دقیقه فقط ~۲۹۰ کاراکتر» defect (fixed here):
 * the old pipeline pushed the WHOLE decoded audio into the engine before
 * pulling any output. The engine buffers pushed audio until `next()` runs its
 * sliding-window drain, so 90 minutes ≈ 345 MB of native allocations
 * (vector-doubling peaks near 700 MB) → native OOM/LMK on real devices.
 * 10–30-minute files only appeared to work because their buffers fit RAM.
 *
 * The engine's own documentation (third_party/tinyasr/src/file.rs) specifies
 * the correct protocol, implemented here as an interleaved producer/consumer
 * loop:
 *   push a bounded chunk → drain ready pieces with next() → repeat →
 *   finish() → drain remaining pieces.
 * That keeps engine RAM at the documented ~2–3 MiB for hour-long recordings.
 *
 * Everything else the mission requires lives here too:
 * - progress from the engine's real decode position;
 * - incremental persistence (transcript row updated while decoding);
 * - per-piece accounting (count, last processed second) persisted for resume;
 * - cancellation that keeps already-transcribed pieces;
 * - a final report computed only from real processing data;
 * - task state independent of any screen (runs in this singleton's scope,
 *   kept alive by TranscriptionService).
 */
@Singleton
class TranscriptionOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: TinyAsrModelManager,
    private val decoder: AudioDecoder,
    private val recordingRepository: RecordingRepository,
    private val transcriptRepository: TranscriptRepository,
    private val billing: TranscriptionBillingManager
) {
    /** وضعیت‌های موردنیاز مأموریت: صف/آماده‌سازی/تبدیل/ذخیره/تکمیل/توقف/لغو/خطا. */
    enum class Phase { IDLE, QUEUED, PREPARING, DECODING, TRANSCRIBING, SAVING, COMPLETED, STOPPED, CANCELLED, FAILED }

    /** آمار واقعی پردازش — مبنای گزارش نهایی؛ هیچ عددی از خودساخته نیست. */
    data class PieceStats(
        val piecesDone: Int = 0,
        val piecesFailed: Int = 0,
        val lastProcessedSec: Float = 0f,
        val wordCount: Int = 0,
        val charCount: Int = 0,
        val coverage: Float = 0f
    )

    data class TaskState(
        val phase: Phase = Phase.IDLE,
        val statusText: String = "برای شروع، یک فایل صوتی انتخاب کنید.",
        val progress: Float = 0f,
        val error: String? = null,
        val fileName: String? = null,
        val fileSizeBytes: Long = 0L,
        val durationMs: Long = 0L,
        val format: AudioFormat? = null,
        val language: String = "fa",
        val startedAtMs: Long = 0L,
        val completedAtMs: Long = 0L,
        val inferenceMs: Long = 0L,
        val rtf: Float? = null,
        val stats: PieceStats = PieceStats(),
        val transcriptId: String? = null,
        val recordingId: String? = null,
        /** متن انباشته‌شده تا همین لحظه (برای نمایش زنده و ذخیرهٔ تدریجی). */
        val transcriptPreview: String = "",
        /** پردازش نیمه‌کاره‌ای وجود دارد که می‌توان ادامه داد. */
        val canResume: Boolean = false
    )

    private companion object {
        const val ENGINE_VERSION = "39021c5"
        /** Push pace: bounded chunks keep the engine window small (file.rs protocol). */
        const val BATCH_SAMPLES = 8_000
        /** DB flush cadence during transcription (~every 12 s of audio). */
        const val SAVE_EVERY_SEC = 12f
        const val TASK_FILE = "transcription_task.json"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = TinyAsrNative()
    private var job: Job? = null

    /** رزرو فعلی مأموریت مالی (فقط مسیر آنلاین) — پس از finish null می‌شود. */
    @Volatile
    private var activeBillingJob: String? = null

    private val _state = MutableStateFlow(TaskState())
    val state: StateFlow<TaskState> = _state.asStateFlow()

    /** Guards engine handle lifecycle between run/cancel/resume. */
    private val lifecycleMutex = Mutex()

    private val taskFile: File get() = File(context.filesDir, TASK_FILE)

    // ------------------------------------------------------------------ API

    private fun canStart(): Boolean = _state.value.phase in setOf(
        Phase.IDLE, Phase.COMPLETED, Phase.FAILED, Phase.CANCELLED, Phase.STOPPED
    )

    /** خطای گیت billing: هیچ پردازشی شروع نشده و هیچ رزروی وجود ندارد. */
    private fun setGateFailure(decision: GateDecision) {
        activeBillingJob = null
        _state.value = _state.value.copy(
            phase = Phase.FAILED,
            statusText = "تبدیل آغاز نشد.",
            error = decision.userMessage(),
            progress = 0f
        )
    }

    /** Keeps the process alive while a long transcription runs (پردازش پس‌زمینه). */
    private fun keepAlive() {
        runCatching { TranscriptionService.start(context) }
    }

    /** تبدیل فایل انتخاب‌شده از حافظهٔ دستگاه (SAF). */
    fun startFromUri(uri: Uri) {
        if (!canStart()) return
        keepAlive()
        launchTask { runPipeline(Source.Saf(uri), resumeFromSec = 0f) }
    }

    /** تبدیل مستقیم یک ضبط آرشیوشده (ضبط داخلی یا وارد‌شده) — بدون کپی مجدد. */
    fun startFromRecording(recordingId: String) {
        if (!canStart()) return
        keepAlive()
        launchTask { runPipeline(Source.Archived(recordingId), resumeFromSec = 0f) }
    }

    /** ادامهٔ پردازش نیمه‌کاره از آخرین قطعهٔ تکمیل‌شده (بدون پردازش دوباره). */
    fun resume() {
        val saved = readTaskFile() ?: return
        val recordingId = saved.optString("recordingId")
        if (saved.optBoolean("completed") || recordingId.isBlank()) return
        if (!canStart()) return
        keepAlive()
        val processedSec = saved.optDouble("processedSec", 0.0).toFloat()
        launchTask { runPipeline(Source.Archived(recordingId), resumeFromSec = processedSec) }
    }

    /**
     * لغو/توقف: منابع آزاد می‌شوند و همهٔ قطعات تکمیل‌شده حفظ می‌مانند
     * (mission §3.10: توقف منابع را آزاد کند و داده‌های قبلی حفظ شود).
     */
    fun cancel() {
        job?.cancel()
        job = null
        val s = _state.value
        if (s.phase != Phase.IDLE && s.phase != Phase.COMPLETED) {
            _state.value = s.copy(
                phase = Phase.CANCELLED,
                statusText = "عملیات لغو شد؛ متن بخش‌های تکمیل‌شده حفظ شد.",
                progress = s.progress
            )
            val tid = s.transcriptId
            if (tid != null) {
                scope.launch {
                    runCatching { transcriptRepository.updateStatus(tid, TranscriptStatus.STOPPED) }
                }
            }
            if (s.recordingId != null) persistTask(s.recordingId!!, completed = false)
            // لغو پیش از موفقیت → fail (بازگشت کامل اعتبار؛ فراخوانی idempotent)
            val cancelledJob = activeBillingJob
            if (cancelledJob != null) {
                scope.launch {
                    runCatching { billing.finish(cancelledJob, BillingOutcome.Failed("user_cancelled"), s.transcriptId) }
                }
                activeBillingJob = null
            }
        }
    }

    /** پاک‌کردن وضعیت پس از مشاهدهٔ نتیجه. */
    fun clearError() {
        if (_state.value.error != null) _state.value = _state.value.copy(error = null)
    }

    /** آیا تبدیل فعالی در جریان است؟ (قفل حذف فایل در حال پردازش) */
    fun isRecordingBusy(recordingId: String): Boolean =
        (_state.value.phase !in setOf(Phase.IDLE, Phase.COMPLETED, Phase.FAILED, Phase.CANCELLED)) &&
            _state.value.recordingId == recordingId

    // ------------------------------------------------------------- pipeline

    private sealed interface Source {
        data class Saf(val uri: Uri) : Source
        data class Archived(val recordingId: String) : Source
    }

    private fun launchTask(block: suspend () -> Unit) {
        if (_state.value.phase !in setOf(Phase.IDLE, Phase.COMPLETED, Phase.FAILED, Phase.CANCELLED, Phase.STOPPED)) return
        job?.cancel()
        // Reset the state SYNCHRONOUSLY on the caller's thread: every observer
        // (UI and tests) must see QUEUED immediately after start/resume, never
        // a stale terminal phase (CI round 4 race: the caller saw CANCELLED
        // because the reset used to happen inside the coroutine).
        _state.value = TaskState(
            phase = Phase.QUEUED,
            statusText = "در صف پردازش…",
            startedAtMs = System.currentTimeMillis()
        )
        job = scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                // cancel() already set the state and the billing finish; keep the persisted partial text.
            } catch (error: Throwable) {
                _state.value = _state.value.copy(
                    phase = Phase.FAILED,
                    statusText = "تبدیل انجام نشد.",
                    error = friendlyError(error)
                )
                // خطای پایپ‌لاین پس از رزرو → fail (بازگشت اعتبار؛ idempotent)
                val billingJob = activeBillingJob
                if (billingJob != null) {
                    scope.launch {
                        runCatching { billing.finish(billingJob, BillingOutcome.Failed("pipeline_error"), _state.value.transcriptId) }
                    }
                    activeBillingJob = null
                }
            }
        }
    }

    private suspend fun runPipeline(source: Source, resumeFromSec: Float) {
        lifecycleMutex.withLock {
            var modelHandle = 0L
            var fileHandle = 0L
            var decodedFile: File? = null
            val startedAt = System.currentTimeMillis()
            try {
                check(TinyAsrNative.isAvailable) {
                    "قابلیت تبدیل در این ساخت در دسترس نیست؛ لطفاً با سازنده تماس بگیرید."
                }
                // ---- پیش‌نرخ: بدون حساب کاربری، حتی مدل‌ها هم دانلود نمی‌شوند ----
                // (ضبط/پخش/آرشیو کاملاً آفلاین و رایگان می‌مانند — فقط تبدیل محدود است)
                if (!billing.isLoggedIn()) {
                    setGateFailure(GateDecision.NeedLogin)
                    return
                }
                // ---- preparing (models) ----
                setPhase(Phase.PREPARING, "دریافت بسته تشخیص گفتار…")
                val models = modelManager.ensureModels { label, fraction ->
                    _state.value = _state.value.copy(
                        statusText = "دریافت $label",
                        progress = fraction
                    )
                }

                // ---- source: archive FIRST so an interruption never loses audio ----
                setPhase(Phase.QUEUED, "آماده‌سازی فایل…")
                val recording: Recording
                when (source) {
                    is Source.Saf -> {
                        val fileMeta = queryDisplayName(source.uri)
                        val staged = copyUriToCache(source.uri)
                        recording = archiveImportedFile(
                            cacheFile = staged,
                            extension = fileMeta.first?.substringAfterLast('.'),
                            suggestedTitle = fileMeta.first?.substringBeforeLast('.')
                                ?.takeIf { it.isNotBlank() }
                                ?: "تبدیل " + java.text.SimpleDateFormat(
                                    "yyyy-MM-dd HH:mm", java.util.Locale.US
                                ).format(java.util.Date()),
                            displayName = fileMeta.first
                        )
                    }
                    is Source.Archived -> {
                        recording = recordingRepository.getRecording(source.recordingId)
                            ?: error("این ضبط در آرشیو پیدا نشد.")
                        val file = File(recording.filePath)
                        require(file.isFile && file.length() > 0L) {
                            "فایل صوتی این ضبط در آرشیو در دسترس نیست."
                        }
                    }
                }
                persistTask(recording.id, completed = false)

                // ---- decoding (real MediaCodec pass, streamed to PCM file) ----
                setPhase(Phase.DECODING, "آماده‌سازی صوت…", progress = 0f)
                val decoded = decoder.decodeForTranscription(recording.filePath) { p ->
                    _state.value = _state.value.copy(
                        progress = (p * 0.2f).coerceIn(0f, 0.2f)
                    )
                }
                val pcmFile: File = decoded.pcmFile
                decodedFile = pcmFile
                require(decoded.sampleRate >= 16_000 && decoded.sampleRate <= 192_000) {
                    "نرخ نمونه‌برداری این فایل پشتیبانی نمی‌شود."
                }
                require(decoded.channels > 0) { "مشخصات صوت معتبر نیست." }
                recordingRepository.update(
                    recording.copy(
                        durationMs = decoded.durationMs,
                        sampleRate = decoded.sampleRate
                    )
                )

                // ---- transcript row created BEFORE decoding starts ----
                val existingTranscriptId = if (resumeFromSec > 0f) {
                    transcriptRepository.latestForRecording(recording.id)?.id
                } else null
                val transcriptId = existingTranscriptId ?: newTranscriptId()
                if (existingTranscriptId == null) {
                    transcriptRepository.insert(
                        Transcript(
                            id = transcriptId,
                            title = recording.title,
                            recordingId = recording.id,
                            audioPath = recording.filePath,
                            audioDurationMs = decoded.durationMs,
                            audioSizeBytes = recording.fileSize,
                            language = "fa",
                            engine = "TinyASR",
                            engineVersion = ENGINE_VERSION,
                            rawText = "",
                            editedText = "",
                            segments = emptyList(),
                            createdAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis(),
                            status = TranscriptStatus.PROCESSING,
                            audioChecksum = sha256(File(recording.filePath))
                        )
                    )
                }

                _state.value = _state.value.copy(
                    fileName = recording.title,
                    fileSizeBytes = recording.fileSize,
                    durationMs = decoded.durationMs,
                    format = recording.format,
                    transcriptId = transcriptId,
                    recordingId = recording.id,
                    statusText = "بررسی اعتبار و رزرو…"
                )

                // ---- billing gate: رزرو/آفلاین پیش از پردازش پولی ----
                // مدت دقیق از decode محلی می‌آید (ceil(N/60) سمت سرور)؛ هیچ بایت
                // صوتی/متنی ارسال نمی‌شود — فقط job_uuid/مدت/نوع ورودی.
                val durationSeconds = max(1L, decoded.durationMs / 1000L)
                val billingSource = if (source is Source.Saf) "file" else "recording"
                when (val decision = billing.gate(recording.id, durationSeconds, billingSource)) {
                    is GateDecision.RunOnline -> activeBillingJob = decision.jobUuid
                    is GateDecision.RunOffline -> {
                        // مصرف آفلاین با مجوز امضاشده ثبت شد؛ complete/fail سمت سرور ندارد
                        activeBillingJob = null
                    }
                    else -> {
                        setGateFailure(decision)
                        return
                    }
                }

                // ---- engine ----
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

                // ---- interleaved streaming transcription ----
                setPhase(Phase.TRANSCRIBING, "در حال تبدیل صوت به متن…")
                val result = streamPcmWithDrain(
                    pcmFile = pcmFile,
                    sampleRate = decoded.sampleRate,
                    channels = decoded.channels,
                    fileHandle = fileHandle,
                    resumeFromSec = resumeFromSec,
                    totalDurationMs = decoded.durationMs
                )

                // ---- saving final result + report ----
                setPhase(Phase.SAVING, "در حال ذخیره متن…")
                transcriptRepository.updateTranscriptionResult(
                    id = transcriptId,
                    rawText = result.text,
                    segments = result.segments,
                    status = if (result.text.isBlank()) TranscriptStatus.FAILED else TranscriptStatus.READY
                )
                persistTask(recording.id, completed = true)

                // نتیجهٔ محلی پایدار شد — پیش از اعلام مالی (ضد از دست رفتن اعتبار پس از کرش)
                val billingJob = activeBillingJob
                if (billingJob != null) {
                    runCatching { billing.markResultSaved(billingJob, transcriptId) }
                }
                // خروجی خالی (مثل صدای خاموش) = محصولی که کاربر باید برایش بپردارد
                // → fail با بازگشت کامل اعتبار (قرارداد: refund کامل)
                val billingOutcome = if (result.text.isBlank()) {
                    BillingOutcome.Failed("no_output")
                } else {
                    BillingOutcome.Completed
                }

                val inferenceMs = System.currentTimeMillis() - startedAt
                val durationSec = decoded.durationMs / 1000f
                val rtf = if (durationSec > 0) (inferenceMs / 1000f) / durationSec else null
                _state.value = _state.value.copy(
                    phase = Phase.COMPLETED,
                    statusText = when {
                        result.piecesFailed == 0 && result.text.isNotBlank() ->
                            "تبدیل با موفقیت پایان یافت و در آرشیو ذخیره شد."
                        result.text.isBlank() ->
                            "تبدیلی متن قابل ذخیره‌ای تولید نشد؛ اعتبار مصرفی بازگشت داده شد."
                        else ->
                            "تبدیل پایان یافت؛ ${result.piecesFailed} بخش با خطا مواجه شد و بقیه ذخیره شدند."
                    },
                    progress = 1f,
                    transcriptPreview = result.text,
                    inferenceMs = inferenceMs,
                    rtf = rtf,
                    completedAtMs = System.currentTimeMillis(),
                    stats = result.stats,
                    error = null
                )

                // اعلام مالی پس از پایان موفق — fire-and-forget؛ شکست شبکه →
                // PendingJobsStore + UsageSyncWorker با همان کلید idempotent تکرار می‌کند
                if (billingJob != null) {
                    scope.launch {
                        runCatching { billing.finish(billingJob, billingOutcome, transcriptId) }
                    }
                    activeBillingJob = null
                }
            } finally {
                if (fileHandle != 0L) runCatching { engine.freeFile(fileHandle) }
                if (modelHandle != 0L) runCatching { engine.freeModels(modelHandle) }
                decodedFile?.delete()
            }
        }
    }

    /**
     * The streaming loop — the heart of the 90-minute fix. Pushes bounded
     * chunks and drains ready pieces after each push, exactly the protocol
     * the engine documents for hour-long recordings; resumes from
     * [resumeFromSec] without re-decoding completed pieces.
     */
    private suspend fun streamPcmWithDrain(
        pcmFile: File,
        sampleRate: Int,
        channels: Int,
        fileHandle: Long,
        resumeFromSec: Float,
        totalDurationMs: Long
    ): StreamResult {
        val frameBytes = channels * 2
        val text = StringBuilder()
        val segments = mutableListOf<TranscriptSegment>()
        var piecesDone = 0
        var piecesFailed = 0
        var lastSaveSec = 0f
        val frame = ByteArray(frameBytes)
        val batch = FloatArray(BATCH_SAMPLES)
        var batchSize = 0
        var phase = 0L
        var frames = 0L
        val startFrame = (resumeFromSec * sampleRate).toLong().coerceAtLeast(0L)
        val totalFramesEstimate = (totalDurationMs * sampleRate / 1000L).coerceAtLeast(1L)

        if (resumeFromSec > 0f) {
            // بازیابی متن و شمارش قطعات قبلی — بدون پردازش دوبارهٔ بخشهای تکمیل‌شده
            text.append(transcriptRepository.latestForRecording(
                _state.value.recordingId.orEmpty()
            )?.rawText.orEmpty())
            piecesDone = readTaskFile()?.optInt("piecesDone", 0) ?: 0
        }

        try {
            BufferedInputStream(FileInputStream(pcmFile), 256 * 1024).use { input ->
            // resume: skip already-processed audio without re-transcribing it
            if (startFrame > 0L) {
                var toSkip = startFrame * frameBytes
                while (toSkip > 0) {
                    val skipped = input.skip(toSkip)
                    if (skipped <= 0) break
                    toSkip -= skipped
                }
                frames = startFrame
            }
            var eof = false
            while (!eof) {
                if (!currentCoroutineContext().isActive) throw CancellationException("cancelled")
                // ---- push one bounded chunk ----
                var batchFilled = false
                while (!batchFilled) {
                    var offset = 0
                    while (offset < frameBytes) {
                        val read = input.read(frame, offset, frameBytes - offset)
                        if (read < 0) break
                        offset += read
                    }
                    if (offset == 0) {
                        eof = true
                        break
                    }
                    require(offset == frameBytes) { "داده PCM ناقص است." }
                    var sum = 0f
                    for (channel in 0 until channels) {
                        val index = channel * 2
                        val sample = ((frame[index + 1].toInt() shl 8) or
                            (frame[index].toInt() and 0xff)).toShort()
                        sum += sample / 32768f
                    }
                    val mono = sum / channels
                    phase += 16_000L
                    while (phase >= sampleRate) {
                        if (batchSize == batch.size) {
                            batchFilled = true
                            break
                        }
                        batch[batchSize++] = mono
                        phase -= sampleRate
                    }
                    frames++
                }
                if (batchSize > 0) {
                    engine.push(fileHandle, batch.copyOf(batchSize))
                    batchSize = 0
                }
                if (eof) engine.finish(fileHandle)

                // ---- drain every ready piece (sliding window keeps RAM bounded) ----
                while (true) {
                    val json = engine.next(fileHandle) ?: break
                    val piece = parsePiece(json, text, segments)
                    piecesDone++
                    if (piece.error) piecesFailed++
                    val processedSec = frames * 1f / sampleRate
                    val coverage = (frames.toFloat() / totalFramesEstimate).coerceIn(0f, 1f)
                    _state.value = _state.value.copy(
                        transcriptPreview = text.toString(),
                        progress = 0.2f + 0.8f * coverage,
                        stats = PieceStats(
                            piecesDone = piecesDone,
                            piecesFailed = piecesFailed,
                            lastProcessedSec = processedSec,
                            wordCount = countWords(text.toString()),
                            charCount = text.length,
                            coverage = coverage
                        )
                    )
                    // ---- incremental persistence (interrupt-safe) ----
                    if (processedSec - lastSaveSec >= SAVE_EVERY_SEC && _state.value.recordingId != null) {
                        lastSaveSec = processedSec
                        saveIncremental(_state.value.transcriptId, text.toString(), segments)
                        persistTask(_state.value.recordingId!!, completed = false, processedSec)
                    }
                }
            }
            }
        } catch (error: CancellationException) {
            // لغو/توقف: همهٔ بخشهای تکمیل‌شده ذخیره می‌شوند و از دست نمی‌روند
            saveIncremental(_state.value.transcriptId, text.toString(), segments)
            throw error
        }

        // final flush already drained inside the loop after finish()
        val finalText = text.toString().trim()
        return StreamResult(
            text = finalText,
            segments = segments,
            piecesFailed = piecesFailed,
            stats = PieceStats(
                piecesDone = piecesDone,
                piecesFailed = piecesFailed,
                lastProcessedSec = frames * 1f / sampleRate,
                wordCount = countWords(finalText),
                charCount = finalText.length,
                coverage = (frames.toFloat() / totalFramesEstimate).coerceIn(0f, 1f)
            )
        )
    }

    private data class StreamResult(
        val text: String,
        val segments: List<TranscriptSegment>,
        val piecesFailed: Int,
        val stats: PieceStats
    )

    private fun parsePiece(
        json: String,
        text: StringBuilder,
        segments: MutableList<TranscriptSegment>
    ): PieceParse {
        var words = 0
        var error = false
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val word = item.optString("text")
                if (word.isBlank()) continue
                words++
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
        } catch (t: Throwable) {
            error = true
        }
        return PieceParse(words, error)
    }

    private data class PieceParse(val words: Int, val error: Boolean)

    private suspend fun saveIncremental(transcriptId: String?, rawText: String, segments: List<TranscriptSegment>) {
        transcriptId ?: return
        transcriptRepository.updateTranscriptionResult(
            id = transcriptId,
            rawText = rawText.trim(),
            segments = segments,
            status = TranscriptStatus.PROCESSING
        )
    }

    private fun setPhase(phase: Phase, status: String, progress: Float = _state.value.progress) {
        _state.value = _state.value.copy(phase = phase, statusText = status, progress = progress)
    }

    // ------------------------------------------------------------ persistence

    private fun persistTask(recordingId: String, completed: Boolean, processedSec: Float? = null) {
        runCatching {
            val json = JSONObject()
                .put("recordingId", recordingId)
                .put("completed", completed)
                .put("processedSec", processedSec?.toDouble() ?: _state.value.stats.lastProcessedSec.toDouble())
                .put("piecesDone", _state.value.stats.piecesDone)
                .put("savedAt", System.currentTimeMillis())
            File(context.filesDir, TASK_FILE).writeText(json.toString())
        }
        if (completed) _state.value = _state.value.copy(canResume = false)
    }

    private fun readTaskFile(): JSONObject? {
        val file = taskFile
        if (!file.isFile) return null
        return runCatching { JSONObject(file.readText()) }.getOrNull()
    }

    /** Called once at app start: an interrupted task becomes resumable. */
    fun restoreInterruptedTask() {
        val saved = readTaskFile() ?: return
        if (saved.optBoolean("completed")) {
            taskFile.delete()
            return
        }
        val recordingId = saved.optString("recordingId")
        if (recordingId.isBlank()) return
        val processedSec = saved.optDouble("processedSec", 0.0).toFloat()
        val current = _state.value
        if (current.phase == Phase.IDLE || current.phase == Phase.COMPLETED ||
            current.phase == Phase.CANCELLED || current.phase == Phase.FAILED
        ) {
            _state.value = current.copy(
                canResume = true,
                phase = Phase.STOPPED,
                recordingId = recordingId,
                statusText = if (processedSec > 1f)
                    "پردازش نیمه‌کاره مانده (حدود ${(processedSec / 60).toInt()} دقیقه انجام شده). می‌توانید ادامه دهید."
                else "پردازش نیمه‌کاره مانده است. می‌توانید ادامه دهید."
            )
        }
    }

    // ------------------------------------------------------------ archiving

    /**
     * SAF path: the audio is archived BEFORE transcription starts, so an
     * interrupted run still has its audio + a Recording row and can resume.
     */
    private suspend fun archiveImportedFile(
        cacheFile: File?,
        extension: String?,
        suggestedTitle: String,
        displayName: String?
    ): Recording {
        requireNotNull(cacheFile) { "خواندن فایل انتخاب‌شده ممکن نیست." }
        require(cacheFile.exists() && cacheFile.length() > 0L) { "فایل انتخاب‌شده خالی است." }
        val id = newRecordingId()
        val ext = (extension ?: "mp3").lowercase().take(5)
        val archiveDir = File(context.filesDir, "recordings").apply { mkdirs() }
        val target = File(archiveDir, "$id.$ext")
        if (!cacheFile.renameTo(target)) {
            cacheFile.copyTo(target, overwrite = true)
            cacheFile.delete()
        }
        val now = System.currentTimeMillis()
        val recording = Recording(
            id = id,
            title = suggestedTitle,
            filePath = target.absolutePath,
            durationMs = 0L,
            fileSize = target.length(),
            mimeType = AudioFormat.fromExtension(ext)?.mimeType ?: "audio/*",
            format = AudioFormat.fromExtension(ext) ?: AudioFormat.MP3,
            createdAt = now,
            updatedAt = now,
            bitrate = 0,
            sampleRate = 0,
            sourceType = SourceType.IMPORTED,
            description = "",
            peaks = emptyList()
        )
        recordingRepository.insert(recording)
        _state.value = _state.value.copy(
            fileName = displayName ?: suggestedTitle,
            fileSizeBytes = target.length()
        )
        return recording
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
            if (size == 0L) size = runCatching {
                context.contentResolver.openInputStream(uri)?.available()?.toLong() ?: 0L
            }.getOrDefault(0L)
            Pair(name, size)
        }

    private suspend fun copyUriToCache(uri: Uri): File = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "transcribe_${System.currentTimeMillis()}.audio")
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "خواندن فایل انتخاب‌شده ممکن نیست." }
            BufferedOutputStream(FileOutputStream(file), 256 * 1024).use { output ->
                input.copyTo(output, 256 * 1024)
            }
        }
        file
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

    private fun countWords(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
}

private fun newTranscriptId(): String = java.util.UUID.randomUUID().toString()
private fun newRecordingId(): String = java.util.UUID.randomUUID().toString()
