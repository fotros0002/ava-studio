package com.ava.studio.feature.transcription

import android.content.Context
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/** مرحلهٔ واقعی هر بسته در فرایند آماده‌سازی (همهٔ مراحل تفکیک‌شده، Issue #7 §1). */
enum class ArtifactPhase { PENDING, DOWNLOADING, VERIFYING, INSTALLING, DONE, FAILED }

/** مرحلهٔ کل فرایند آماده‌سازی بسته‌های گفتار. */
enum class PrepPhase { IDLE, RUNNING, PAUSED, READY, FAILED }

data class ArtifactProgress(
    val key: String,
    /** نام نمایشی غیرتخصصی برای کاربر (Issue #7 §2). */
    val displayName: String,
    /** نام فنی — فقط در بخش تشخیصی/دربارهٔ برنامه نمایش داده می‌شود. */
    val technicalName: String,
    val phase: ArtifactPhase,
    /** بایت واقعی دریافت‌شده از فایل فشردهٔ بسته. */
    val bytesReceived: Long,
    /** حجم کل فایل فشرده از سرور؛ ۰ یعنی سرور حجم را اعلام نکرده (بدون درصد ساختگی). */
    val totalBytes: Long,
    /** سرعت واقعی بایت/ثانیه؛ null یعنی پنجرهٔ نمونه‌برداری هنوز کافی نیست. */
    val speedBps: Long?,
    /** ETA واقعی؛ null یعنی «در حال محاسبهٔ زمان باقیمانده». */
    val etaSeconds: Int?
)

data class PrepState(
    val phase: PrepPhase = PrepPhase.IDLE,
    val artifacts: List<ArtifactProgress> = emptyList(),
    val error: String? = null,
    val storageNeededBytes: Long = 0L,
    val storageFreeBytes: Long = 0L,
    val attempt: Int = 0
)

/**
 * دانلود، اعتبارسنجی و نصب بسته‌های تشخیص گفتار فارسی.
 *
 * خروجی موتور فقط پس از دانلودِ کامل + تطبیق checksum (Git-blob SHA-1 روی فایل
 * فشردهٔ upstream، همان SHA1("blob <len>\0" + bytes)) + بازکردن gzip با تأیید
 * حجم دقیق فایل نصب‌شده، «آماده» محسوب می‌شود؛ فایل ناقص هرگز نصب‌شده ثبت
 * نمی‌شود. pause واقعی (نگه‌داشتن فایل نیمه‌کاره) و resume واقعی (ادامهٔ
 * HTTP Range؛ اگر سرور بازهٔ بایت را نداد، از صفر با همان اعتبارسنجی) دارد.
 */
@Singleton
class TinyAsrModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    data class Models(val recognizer: File, val vad: File)

    data class ArtifactInfo(
        val key: String,
        /** نام فایل نصب‌شده روی حافظه (توسعه‌یافته). */
        val name: String,
        val displayName: String,
        val technicalName: String,
        /** حجم دقیق فایل فشردهٔ upstream — همان طول git blob. */
        val compressedBytes: Long,
        /** حجم دقیق فایل پس از نصب (توسعه‌یافته) — مبنای اعتبارسنجی روی حافظه. */
        val expandedBytes: Long,
        val url: String,
        val gitBlobSha1: String,
        val file: File
    ) {
        /** نام فایل موقت دانلود فشرده. */
        fun compressedPartFile(dir: File): File = File(dir, "$name.gz.part")
        /** نام فایل موقت پس از بازکردن gzip. */
        fun expandedPartFile(dir: File): File = File(dir, "$name.part")
    }

    enum class ModelState { NOT_DOWNLOADED, DOWNLOADING, READY, CORRUPT }

    data class LanguageModelState(
        val state: ModelState,
        val recognizer: ArtifactInfo,
        val vad: ArtifactInfo
    )

    private companion object {
        const val DOWNLOAD_ATTEMPTS = 4
        const val RESUME_ATTEMPTS = 6
        const val STORAGE_HEADROOM_BYTES = 20L * 1024 * 1024
        const val EMIT_MIN_INTERVAL_MS = 200L
        const val RECOGNIZER_COMPRESSED = 35_815_700L
        const val RECOGNIZER_EXPANDED = 40_114_515L
        const val VAD_COMPRESSED = 1_936_861L
        const val VAD_EXPANDED = 2_204_103L
        const val RECOGNIZER_URL =
            "https://raw.githubusercontent.com/dkaraush/tinyasr/39021c5372df3d311c9968583c60331e03ab097b/models/fa.tzf.gz"
        const val VAD_URL =
            "https://raw.githubusercontent.com/dkaraush/tinyasr/39021c5372df3d311c9968583c60331e03ab097b/models/silero_vad.onnx.gz"
        const val RECOGNIZER_SHA = "548616f1c77cf1bc24e23b851b1d4f83310f2871"
        const val VAD_SHA = "a7c248644718ed29544de783889463a292995045"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prep = MutableStateFlow(PrepState())
    private var prepJob: Job? = null
    private val paused = AtomicBoolean(false)

    private val directory get() = File(context.noBackupFilesDir, "tinyasr").apply { mkdirs() }

    private val artifacts: List<ArtifactInfo> = listOf(
        ArtifactInfo(
            key = "fa",
            name = "fa.tzf",
            displayName = "بسته تشخیص گفتار فارسی",
            technicalName = "fa.tzf",
            compressedBytes = RECOGNIZER_COMPRESSED,
            expandedBytes = RECOGNIZER_EXPANDED,
            url = RECOGNIZER_URL,
            gitBlobSha1 = RECOGNIZER_SHA,
            file = File(directory, "fa.tzf")
        ),
        ArtifactInfo(
            key = "vad",
            name = "silero_vad.onnx",
            displayName = "قابلیت تشخیص لحظه‌های گفتار",
            technicalName = "silero_vad.onnx",
            compressedBytes = VAD_COMPRESSED,
            expandedBytes = VAD_EXPANDED,
            url = VAD_URL,
            gitBlobSha1 = VAD_SHA,
            file = File(directory, "silero_vad.onnx")
        )
    )

    /** For legacy call sites: the recognizer and VAD artifact descriptors. */
    val recognizerInfo: ArtifactInfo get() = artifacts[0]
    val vadInfo: ArtifactInfo get() = artifacts[1]

    /** وضعیت زندهٔ آماده‌سازی — منبع واحد حقیقت برای همهٔ صفحات. */
    val prepState: StateFlow<PrepState> = prep.asStateFlow()

    /** وضعیت واقعی فایل‌های روی حافظه (فایل ناقص هرگز READY نیست). */
    fun currentState(): LanguageModelState {
        val (fa, vad) = artifacts
        val state = when {
            prepJob?.isActive == true -> ModelState.DOWNLOADING
            !fa.file.isFile || fa.file.length() != fa.expandedBytes ||
                !vad.file.isFile || vad.file.length() != vad.expandedBytes -> {
                if (fa.file.isFile || vad.file.isFile) ModelState.CORRUPT
                else ModelState.NOT_DOWNLOADED
            }
            else -> ModelState.READY
        }
        return LanguageModelState(state, fa, vad)
    }

    fun isReady(): Boolean = currentState().state == ModelState.READY

    /** حذف کامل بسته‌ها؛ فایل نیمه‌کاره هم پاک می‌شود (کاربر درخواست کرده است). */
    fun deleteModels(): Int {
        prepJob?.cancel()
        prepJob = null
        var deleted = 0
        directory.listFiles()?.forEach { f -> if (f.delete()) deleted++ }
        prep.value = PrepState(phase = PrepPhase.IDLE, artifacts = idleArtifacts())
        return deleted
    }

    // ---------------------------------------------------------------------
    // Public prep control (real pause / resume / cancel / retry)
    // ---------------------------------------------------------------------

    /** شروع (یا ادامهٔ پس از pause) فرایند آماده‌سازی؛ اگر در حال اجرا است، کاری نمی‌کند. */
    fun prepare() {
        if (prepJob?.isActive == true) return
        if (isReady()) {
            prep.value = PrepState(phase = PrepPhase.READY, artifacts = doneArtifacts())
            return
        }
        paused.set(false)
        prepJob = scope.launch { runPreparation() }
    }

    /** توقف واقعی: فایل نیمه‌کاره نگه داشته می‌شود تا با «ادامه» از همان‌جا برسد. */
    fun pause() {
        if (prepJob?.isActive == true) paused.set(true)
    }

    /** لغو واقعی: فایل ناقص حذف می‌شود و وضعیت به ابتدا برمی‌گردد. */
    fun cancel() {
        prepJob?.cancel()
        prepJob = null
        artifacts.forEach { it.compressedPartFile(directory).delete() }
        prep.value = PrepState(phase = PrepPhase.IDLE, artifacts = idleArtifacts())
    }

    private suspend fun runPreparation() {
        val (fa, vad) = artifacts
        val needed = fa.compressedBytes + vad.compressedBytes + fa.expandedBytes +
            vad.expandedBytes + STORAGE_HEADROOM_BYTES
        val free = runCatching { StatFs(directory.path).availableBytes }.getOrDefault(0L)
        val attempt = prep.value.attempt + 1
        if (free in 1 until needed) {
            prep.value = PrepState(
                phase = PrepPhase.FAILED,
                artifacts = idleArtifacts(),
                error = "فضای ذخیره‌سازی کافی نیست؛ حدود " +
                    "${formatBytes(needed - free)} دیگر باید آزاد شود. فایل‌های شما امن هستند.",
                storageNeededBytes = needed,
                storageFreeBytes = free,
                attempt = attempt
            )
            return
        }
        prep.value = PrepState(
            phase = PrepPhase.RUNNING,
            artifacts = initialArtifacts(),
            storageNeededBytes = needed,
            storageFreeBytes = free,
            attempt = attempt
        )
        try {
            for (artifact in artifacts) {
                if (artifact.file.isFile && artifact.file.length() == artifact.expandedBytes) {
                    updateArtifact(artifact.key) { it.copy(phase = ArtifactPhase.DONE) }
                    continue
                }
                installArtifact(artifact)
            }
            prep.value = prep.value.copy(phase = PrepPhase.READY, error = null)
        } catch (signal: PauseSignal) {
            prep.value = prep.value.copy(phase = PrepPhase.PAUSED)
        } catch (error: CancellationException) {
            artifacts.forEach { it.compressedPartFile(directory).delete() }
            prep.value = PrepState(phase = PrepPhase.IDLE, artifacts = idleArtifacts())
            throw error
        } catch (error: Throwable) {
            prep.value = prep.value.copy(
                phase = PrepPhase.FAILED,
                error = friendlyError(error),
                attempt = attempt
            )
        }
    }

    private suspend fun installArtifact(artifact: ArtifactInfo) {
        val part = artifact.compressedPartFile(directory)
        updateArtifact(artifact.key) {
            it.copy(phase = ArtifactPhase.DOWNLOADING, bytesReceived = part.takeIf(File::isFile)?.length() ?: 0L)
        }
        downloadVerified(artifact, part)
        updateArtifact(artifact.key) { it.copy(phase = ArtifactPhase.VERIFYING, speedBps = null, etaSeconds = null) }
        verifyCompressed(artifact, part)
        updateArtifact(artifact.key) { it.copy(phase = ArtifactPhase.INSTALLING) }
        expandAndInstall(artifact, part)
        updateArtifact(artifact.key) {
            it.copy(
                phase = ArtifactPhase.DONE,
                bytesReceived = artifact.compressedBytes,
                totalBytes = artifact.compressedBytes,
                speedBps = null,
                etaSeconds = null
            )
        }
    }

    // ---------------------------------------------------------------------
    // Download with real resume + retry
    // ---------------------------------------------------------------------

    private suspend fun downloadVerified(artifact: ArtifactInfo, part: File) {
        var lastError: Throwable? = null
        var attempt = 0
        while (attempt < RESUME_ATTEMPTS) {
            attempt++
            if (paused.get()) throw PauseSignal()
            try {
                downloadOnce(artifact, part)
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: PauseSignal) {
                throw error
            } catch (error: IOException) {
                // transient (HTTP 5xx, connection reset, pause-check races): retryable
                lastError = error
                kotlinx.coroutines.delay(2_000L shl (attempt - 1).coerceAtMost(3)) // 2s,4s,8s,8s…
            } catch (error: Throwable) {
                // permanent (HTTP 4xx, size mismatch): fail fast, no pointless retries
                throw error
            }
        }
        throw IOException(lastError?.message ?: "اتصال شبکه در طول دانلود ناموفق ماند.")
    }

    private suspend fun downloadOnce(artifact: ArtifactInfo, part: File) {
        artifact.file.parentFile?.mkdirs()
        part.parentFile?.mkdirs()
        val resumeFrom = part.takeIf(File::isFile)?.length() ?: 0L
        // A wrong-size leftover is never trusted for resume.
        val validResume = resumeFrom in 1 until artifact.compressedBytes
        val offset = if (validResume) resumeFrom else 0L
        val telemetry = ModelPrepLogic()
        telemetry.reset()
        var lastEmit = 0L
        var received = offset

        fun emit(force: Boolean, phase: ArtifactPhase = ArtifactPhase.DOWNLOADING) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmit < EMIT_MIN_INTERVAL_MS) return
            lastEmit = now
            val snap = telemetry.sample(now, received, artifact.compressedBytes)
            updateArtifact(artifact.key) {
                it.copy(
                    phase = phase,
                    bytesReceived = received,
                    totalBytes = artifact.compressedBytes,
                    speedBps = snap?.speedBps,
                    etaSeconds = snap?.etaSeconds
                )
            }
        }

        emit(force = true)
        val connection = (URL(artifact.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AVA-Studio")
            if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
        }
        var resumed = false
        try {
            connection.connect()
            when {
                connection.responseCode >= 500 ->
                    throw IOException("سرور بسته‌ها موقتاً پاسخگو نیست (HTTP ${connection.responseCode})")
                connection.responseCode == 206 -> resumed = true
                connection.responseCode in 200..299 -> { resumed = false; received = 0L }
                else -> throw IllegalStateException("دریافت بسته ناموفق بود: HTTP ${connection.responseCode}")
            }
            if (!resumed) part.delete()
            val totalFromServer = connection.contentLengthLong + if (resumed) offset else 0L
            val total = if (totalFromServer > 0L) totalFromServer else artifact.compressedBytes
            telemetry.reset()
            BufferedOutputStream(FileOutputStream(part, resumed)).use { output ->
                connection.inputStream.buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (paused.get()) throw PauseSignal()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        check(received <= artifact.compressedBytes) {
                            "حجم بسته با manifest رسمی مطابقت ندارد."
                        }
                        output.write(buffer, 0, count)
                        emit(force = false)
                    }
                }
            }
            check(received == artifact.compressedBytes) { "دریافت بسته ناقص است؛ دوباره تلاش می‌شود." }
            emit(force = true)
        } catch (error: Throwable) {
            if (error !is PauseSignal && error !is CancellationException) {
                // keep the partial file for a real resume; only 4xx/mismatch wipes it
                if (error is IllegalStateException) part.delete()
            }
            throw error
        } finally {
            connection.disconnect()
        }
    }

    /** اعتبارسنجی واقعی روی فایل دانلودشده: SHA-1 گیت روی بایت‌های فشرده. */
    private suspend fun verifyCompressed(artifact: ArtifactInfo, part: File) =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update("blob ${artifact.compressedBytes}\u0000".toByteArray(Charsets.UTF_8))
            BufferedInputStream(part.inputStream(), 64 * 1024).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (paused.get()) throw PauseSignal()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual.equals(artifact.gitBlobSha1, ignoreCase = true)) {
                "بستهٔ دریافت‌شده معتبر نیست (تطبیق checksum ناموفق)؛ دوباره تلاش می‌شود."
            }
        }

    /** نصب واقعی: بازکردن gzip + تأیید حجم دقیق فایل نصب‌شده، سپس rename اتمیک. */
    private suspend fun expandAndInstall(artifact: ArtifactInfo, compressed: File) =
        withContext(Dispatchers.IO) {
            val expandedPart = artifact.expandedPartFile(directory)
            try {
                GZIPInputStream(BufferedInputStream(compressed.inputStream())).use { input ->
                    BufferedOutputStream(expandedPart.outputStream()).use { out ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (paused.get()) throw PauseSignal()
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                        }
                    }
                }
                check(expandedPart.length() == artifact.expandedBytes) {
                    "فایل نصب‌شده حجم درست را ندارد (ناقص یا خراب)."
                }
                if (artifact.file.exists()) artifact.file.delete()
                check(expandedPart.renameTo(artifact.file)) { "ذخیرهٔ بسته روی حافظه ناموفق بود." }
            } finally {
                expandedPart.delete()
                compressed.delete()
            }
        }

    // ---------------------------------------------------------------------
    // Legacy suspend API (kept for orchestrators/tests): awaits READY
    // ---------------------------------------------------------------------

    suspend fun ensureModels(onProgress: (String, Float) -> Unit = { _, _ -> }): Models =
        withContext(Dispatchers.IO) {
            if (isReady()) return@withContext Models(artifacts[0].file, artifacts[1].file)
            prepare()
            val totalCompressed = artifacts.sumOf { it.compressedBytes }
            // forward overall progress to legacy callback consumers
            val forwarder = launch {
                var lastLabel = ""
                while (true) {
                    val state = prep.value
                    val active = state.artifacts.firstOrNull {
                        it.phase == ArtifactPhase.DOWNLOADING
                    }
                    if (active != null) {
                        val done = state.artifacts
                            .filter { it.phase == ArtifactPhase.DONE }
                            .sumOf { it.totalBytes }
                        val fraction = ((done + active.bytesReceived).toFloat() / totalCompressed)
                            .coerceIn(0f, 1f)
                        if (active.displayName != lastLabel || fraction >= 0f) {
                            lastLabel = active.displayName
                            onProgress(active.displayName, fraction)
                        }
                    }
                    kotlinx.coroutines.delay(300)
                }
            }
            try {
                val terminal = prepState.first {
                    it.phase == PrepPhase.READY || it.phase == PrepPhase.FAILED
                }
                if (terminal.phase == PrepPhase.FAILED) {
                    throw IllegalStateException(terminal.error ?: "آماده‌سازی بسته‌های گفتار ناموفق بود.")
                }
                Models(artifacts[0].file, artifacts[1].file)
            } finally {
                forwarder.cancel()
            }
        }

    // ---------------------------------------------------------------------
    // State helpers
    // ---------------------------------------------------------------------

    private fun idleArtifacts(): List<ArtifactProgress> = artifacts.map {
        ArtifactProgress(
            key = it.key,
            displayName = it.displayName,
            technicalName = it.technicalName,
            phase = ArtifactPhase.PENDING,
            bytesReceived = 0L,
            totalBytes = it.compressedBytes,
            speedBps = null,
            etaSeconds = null
        )
    }

    private fun initialArtifacts(): List<ArtifactProgress> = artifacts.map {
        val partBytes = it.compressedPartFile(directory).takeIf(File::isFile)?.length() ?: 0L
        ArtifactProgress(
            key = it.key,
            displayName = it.displayName,
            technicalName = it.technicalName,
            phase = ArtifactPhase.PENDING,
            bytesReceived = if (it.file.isFile && it.file.length() == it.expandedBytes) it.compressedBytes else partBytes,
            totalBytes = it.compressedBytes,
            speedBps = null,
            etaSeconds = null
        )
    }

    private fun doneArtifacts(): List<ArtifactProgress> = artifacts.map {
        ArtifactProgress(
            key = it.key,
            displayName = it.displayName,
            technicalName = it.technicalName,
            phase = ArtifactPhase.DONE,
            bytesReceived = it.compressedBytes,
            totalBytes = it.compressedBytes,
            speedBps = null,
            etaSeconds = null
        )
    }

    private inline fun updateArtifact(key: String, transform: (ArtifactProgress) -> ArtifactProgress) {
        val current = prep.value
        val updated = current.artifacts.map { if (it.key == key) transform(it) else it }
        prep.value = current.copy(artifacts = updated)
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is IOException -> "دریافت بسته در اینترنت ناموفق ماند: ${error.message}. اتصال را بررسی کنید و «تلاش مجدد» را بزنید؛ فایل‌های شما امن هستند."
        is IllegalStateException -> error.message ?: "آماده‌سازی بسته‌های گفتار ناموفق بود."
        else -> "آماده‌سازی بسته‌های گفتار ناموفق بود: ${error.message}. فایل‌های شما امن هستند."
    }

    private class PauseSignal : RuntimeException()

    /** فرمت حجم فارسی — برای پیام فضا (بدون وابستگی به UI). */
    private fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) "${"%.1f".format(mb)} مگابایت" else "${bytes / 1024} کیلوبایت"
    }
}
