package com.ava.studio.feature.transcription

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.audio.processing.AudioDecoder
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
import javax.inject.Inject
import kotlin.math.max

data class TranscriptionUiState(
    val status: String = "برای شروع، یک فایل صوتی انتخاب کنید.",
    val progress: Float = 0f,
    val busy: Boolean = false,
    val transcript: String = "",
    val error: String? = null
)

@HiltViewModel
class TranscriptionViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelManager: TinyAsrModelManager,
    private val decoder: AudioDecoder
) : ViewModel() {
    private val _state = MutableStateFlow(TranscriptionUiState())
    val state: StateFlow<TranscriptionUiState> = _state.asStateFlow()
    private var job: Job? = null
    private val engine = TinyAsrNative()

    fun transcribe(uri: Uri) {
        if (_state.value.busy) return
        if (!TinyAsrNative.isAvailable) {
            _state.value = _state.value.copy(
                error = "کتابخانه بومی TinyASR هنوز در این ساخت نصب نشده است. ابتدا زیرماژول و ابزار Rust را طبق راهنمای توسعه آماده کنید."
            )
            return
        }
        job = viewModelScope.launch {
            _state.value = TranscriptionUiState(status = "آماده‌سازی فایل…", busy = true)
            var modelHandle = 0L
            var fileHandle = 0L
            var decodedFile: File? = null
            var inputFile: File? = null
            try {
                val models = modelManager.ensureModels { label, fraction ->
                    _state.value = _state.value.copy(status = "دریافت $label", progress = fraction)
                }
                _state.value = _state.value.copy(status = "بارگذاری موتور تشخیص گفتار…", progress = 0.02f)
                inputFile = copyUriToCache(uri)
                val decoded = decoder.decodeForTranscription(inputFile.absolutePath)
                decodedFile = decoded.pcmFile
                require(decoded.sampleRate > 0 && decoded.channels > 0) { "مشخصات صوت معتبر نیست." }

                modelHandle = withContext(Dispatchers.Default) {
                    engine.loadModels(models.recognizer.absolutePath, models.vad.absolutePath, max(1, Runtime.getRuntime().availableProcessors() / 2))
                }
                check(modelHandle != 0L) { "بارگذاری مدل فارسی ناموفق بود." }
                fileHandle = engine.createFile(modelHandle, "fa", 4)
                check(fileHandle != 0L) { "ساخت نشست تبدیل فارسی ناموفق بود." }

                _state.value = _state.value.copy(status = "در حال تبدیل صوت به متن…", progress = 0f)
                streamPcm(decoded.pcmFile, decoded.sampleRate, decoded.channels, fileHandle)
                engine.finish(fileHandle)
                val text = StringBuilder()
                while (true) {
                    val json = engine.next(fileHandle) ?: break
                    val words = JSONArray(json)
                    for (i in 0 until words.length()) {
                        val item = words.optJSONObject(i) ?: continue
                        val word = item.optString("text")
                        if (word.isNotBlank()) {
                            if (text.isNotEmpty() && !word.startsWith("\n")) text.append(' ')
                            text.append(word)
                        }
                    }
                }
                _state.value = _state.value.copy(
                    status = "تبدیل با موفقیت پایان یافت.",
                    progress = 1f,
                    busy = false,
                    transcript = text.toString().trim(),
                    error = null
                )
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _state.value = _state.value.copy(
                    status = "تبدیل انجام نشد.",
                    busy = false,
                    error = error.message ?: "خطای نامشخص"
                )
            } finally {
                if (fileHandle != 0L) runCatching { engine.freeFile(fileHandle) }
                if (modelHandle != 0L) runCatching { engine.freeModels(modelHandle) }
                decodedFile?.delete()
                inputFile?.delete()
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = _state.value.copy(busy = false, status = "عملیات لغو شد.")
    }

    fun clearTranscript() {
        _state.value = _state.value.copy(transcript = "", error = null)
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
                        _state.value = _state.value.copy(
                            progress = (file.length().toDouble().let { if (it <= 0) 0.0 else (frames * frameBytes / it).coerceIn(0.0, 1.0) }).toFloat()
                        )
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
