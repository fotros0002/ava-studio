package com.ava.studio.feature.transcription

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads and verifies the upstream TinyASR artifacts. GitHub's Git-blob SHA-1
 * is used here (SHA1("blob <length>\\0" + bytes)), not a plain-file SHA-1.
 * Compressed files are expanded to the exact on-disk format expected by tinyasr_load_file.
 */
@Singleton
class TinyAsrModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /** Retry transient failures (HTTP 5xx, IO errors) with exponential backoff. */
    private companion object {
        const val DOWNLOAD_ATTEMPTS = 4
    }

    data class Models(val recognizer: File, val vad: File)

    private val directory get() = File(context.noBackupFilesDir, "tinyasr").apply { mkdirs() }

    /** Artifact metadata for the language/model manager UI (real sizes). */
    data class ArtifactInfo(
        val name: String,
        val displayName: String,
        val expectedBytes: Long,
        val file: File
    )

    /**
     * Real on-disk model states (Issue #7 C). CORRUPT means the file exists but
     * its size differs from the pinned manifest — it must never be reported
     * as ready; deleteModels() clears it for a clean re-download.
     */
    enum class ModelState { NOT_DOWNLOADED, DOWNLOADING, READY, CORRUPT }

    data class LanguageModelState(
        val state: ModelState,
        val recognizer: ArtifactInfo,
        val vad: ArtifactInfo
    )

    val recognizerInfo: ArtifactInfo
        get() = ArtifactInfo(
            name = "fa.tzf",
            displayName = "مدل فارسی TinyASR",
            expectedBytes = 35_815_700L,
            file = File(directory, "fa.tzf")
        )

    val vadInfo: ArtifactInfo
        get() = ArtifactInfo(
            name = "silero_vad.onnx",
            displayName = "مدل تشخیص گفتار Silero VAD",
            expectedBytes = 1_936_861L,
            file = File(directory, "silero_vad.onnx")
        )

    /** Current real state, computed from the pinned manifest sizes. */
    fun currentState(): LanguageModelState {
        val rec = recognizerInfo
        val vad = vadInfo
        val state = when {
            !rec.file.isFile || rec.file.length() <= 0L || !vad.file.isFile || vad.file.length() <= 0L ->
                ModelState.NOT_DOWNLOADED
            rec.file.length() != rec.expectedBytes || vad.file.length() != vad.expectedBytes ->
                ModelState.CORRUPT
            else -> ModelState.READY
        }
        return LanguageModelState(state, rec, vad)
    }

    /** Deletes all model artifacts (user-initiated removal / corrupt recovery). */
    fun deleteModels(): Int {
        var deleted = 0
        directory.listFiles()?.forEach { f -> if (f.delete()) deleted++ }
        return deleted
    }

    suspend fun ensureModels(onProgress: (String, Float) -> Unit = { _, _ -> }): Models =
        withContext(Dispatchers.IO) {
            val model = ensureArtifact(
                name = "fa.tzf",
                compressedName = "fa.tzf.gz",
                url = "https://raw.githubusercontent.com/dkaraush/tinyasr/39021c5372df3d311c9968583c60331e03ab097b/models/fa.tzf.gz",
                expectedBytes = 35_815_700L,
                expectedGitBlobSha1 = "548616f1c77cf1bc24e23b851b1d4f83310f2871",
                onProgress = { onProgress("مدل فارسی", it) }
            )
            val vad = ensureArtifact(
                name = "silero_vad.onnx",
                compressedName = "silero_vad.onnx.gz",
                url = "https://raw.githubusercontent.com/dkaraush/tinyasr/39021c5372df3d311c9968583c60331e03ab097b/models/silero_vad.onnx.gz",
                expectedBytes = 1_936_861L,
                expectedGitBlobSha1 = "a7c248644718ed29544de783889463a292995045",
                onProgress = { onProgress("مدل تشخیص گفتار", it) }
            )
            Models(model, vad)
        }

    private suspend fun ensureArtifact(
        name: String,
        compressedName: String,
        url: String,
        expectedBytes: Long,
        expectedGitBlobSha1: String,
        onProgress: (Float) -> Unit
    ): File {
        val output = File(directory, name)
        if (output.isFile && output.length() > 0L) return output

        val compressed = File(directory, "$compressedName.part")
        downloadVerified(url, compressed, expectedBytes, expectedGitBlobSha1, onProgress)
        val expandedPart = File(directory, "$name.part")
        try {
            GZIPInputStream(BufferedInputStream(compressed.inputStream())).use { input ->
                BufferedOutputStream(expandedPart.outputStream()).use { out ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                    }
                }
            }
            require(expandedPart.length() > 0L) { "فایل مدل پس از استخراج خالی است." }
            if (output.exists()) output.delete()
            check(expandedPart.renameTo(output)) { "ذخیره مدل روی حافظه ناموفق بود." }
        } finally {
            compressed.delete()
            expandedPart.delete()
        }
        return output
    }

    private suspend fun downloadVerified(
        source: String,
        destination: File,
        expectedBytes: Long,
        expectedGitBlobSha1: String,
        onProgress: (Float) -> Unit
    ) {
        var lastError: Throwable? = null
        repeat(DOWNLOAD_ATTEMPTS) { attempt ->
            if (attempt > 0) {
                onProgress(0f)
                kotlinx.coroutines.delay(2_000L * (1 shl (attempt - 1))) // 2s, 4s, 8s
            }
            try {
                downloadOnce(source, destination, expectedBytes, expectedGitBlobSha1, onProgress)
                return
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: java.io.IOException) {
                // transient (HTTP 5xx, connection resets): retryable
                lastError = error
            } catch (error: Throwable) {
                // permanent (HTTP 4xx, verification mismatch): fail immediately
                throw error
            }
        }
        throw IllegalStateException(
            "دانلود مدل پس از $DOWNLOAD_ATTEMPTS تلاش ناموفق بود: ${lastError?.message}",
            lastError
        )
    }

    private suspend fun downloadOnce(
        source: String,
        destination: File,
        expectedBytes: Long,
        expectedGitBlobSha1: String,
        onProgress: (Float) -> Unit
    ) {
        destination.parentFile?.mkdirs()
        val connection = (URL(source).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AVA-Studio")
        }
        try {
            connection.connect()
            if (connection.responseCode >= 500) {
                throw java.io.IOException("سرور مدل موقتاً پاسخگو نیست (HTTP ${connection.responseCode})")
            }
            check(connection.responseCode in 200..299) {
                "دریافت مدل ناموفق بود: HTTP ${connection.responseCode}"
            }
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update("blob $expectedBytes\u0000".toByteArray(Charsets.UTF_8))
            var received = 0L
            destination.outputStream().buffered().use { output ->
                connection.inputStream.buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        check(received <= expectedBytes) { "حجم مدل با manifest رسمی مطابقت ندارد." }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        onProgress((received.toFloat() / expectedBytes).coerceIn(0f, 1f))
                    }
                }
            }
            check(received == expectedBytes) { "دانلود ناقص است؛ دوباره تلاش کنید." }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual.equals(expectedGitBlobSha1, ignoreCase = true)) {
                "اعتبارسنجی مدل ناموفق بود؛ فایل دریافت‌شده معتبر نیست."
            }
        } catch (error: Throwable) {
            destination.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }
}
