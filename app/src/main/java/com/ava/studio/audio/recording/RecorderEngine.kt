package com.ava.studio.audio.recording

import android.content.Context
import android.media.AudioRecord
import android.os.PowerManager
import android.media.audiofx.NoiseSuppressor
import com.ava.studio.audio.encoding.AacStreamEncoder
import com.ava.studio.audio.encoding.StreamingMp3Encoder
import com.ava.studio.audio.encoding.WavStreamWriter
import com.ava.studio.audio.processing.FftProcessor
import com.ava.studio.core.permissions.Permissions
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.AudioFormat as OutputFormat
import com.ava.studio.domain.model.BookmarkMark
import com.ava.studio.domain.model.RecordSettings
import com.ava.studio.domain.model.RecordingState
import com.ava.studio.domain.model.StoppedRecording
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * The AVA audio engine core.
 * AudioRecord (PCM) -> live analysis (RMS / FFT / waveform peaks)
 *                  -> streaming encode (MP3 via LAME / WAV / M4A) -> temp file.
 *
 * All heavy work happens on a dedicated thread; UI observes StateFlows.
 * Designed for long, background and screen-off recordings.
 */
@Singleton
class RecorderEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileManager: AudioFileManager
) {

    companion object {
        const val FFT_WINDOW = 2048
        const val FRAMES_PER_CHUNK = 2048
        const val BAND_COUNT = 42
        const val DISPLAY_PEAKS = 130
        private const val FFT_UPDATE_EVERY = 2
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _bands = MutableStateFlow(FloatArray(BAND_COUNT))
    val bands: StateFlow<FloatArray> = _bands.asStateFlow()

    private val _livePeaks = MutableStateFlow<List<Float>>(emptyList())
    val livePeaks: StateFlow<List<Float>> = _livePeaks.asStateFlow()

    private val _liveBookmarks = MutableStateFlow<List<BookmarkMark>>(emptyList())
    val liveBookmarks: StateFlow<List<BookmarkMark>> = _liveBookmarks.asStateFlow()

    private val _liveSizeBytes = MutableStateFlow(0L)
    val liveSizeBytes: StateFlow<Long> = _liveSizeBytes.asStateFlow()

    private val _lastStopped = MutableStateFlow<StoppedRecording?>(null)
    val lastStopped: StateFlow<StoppedRecording?> = _lastStopped.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var encoder: AutoCloseable? = null
    private var tempFile: java.io.File? = null
    private var workerThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val fftProcessor = FftProcessor(FFT_WINDOW)
    private val monoWindow = FloatArray(FFT_WINDOW)
    private val fullPeaks = mutableListOf<Float>()
    private val displayPeaks = ArrayDeque<Float>(DISPLAY_PEAKS)

    private var settings: RecordSettings = RecordSettings()
    private var sampleRateHz: Int = 48000
    private var channels: Int = 1
    private var totalFrames = 0L

    @Volatile private var running = false
    @Volatile private var paused = false

    val currentSettings: RecordSettings get() = settings

    private fun durationMs(): Long = totalFrames * 1000L / sampleRateHz

    /** Starts a real recording session from the device microphone. */
    fun start(newSettings: RecordSettings): Boolean {
        if (_state.value != RecordingState.Idle) return false
        if (!Permissions.hasRecordAudio(context)) {
            _error.value = "برای ضبط، اجازه دسترسی به میکروفون لازم است"
            return false
        }
        _error.value = null
        settings = newSettings
        channels = if (settings.stereo) 2 else 1
        sampleRateHz = settings.sampleRate.hz
        totalFrames = 0
        fullPeaks.clear()
        displayPeaks.clear()
        _livePeaks.value = emptyList()
        _liveBookmarks.value = emptyList()
        _bands.value = FloatArray(BAND_COUNT)
        _liveSizeBytes.value = 0

        if (!prepareAudioRecord()) return false
        if (!prepareEncoder()) {
            // Encoder failed: do not leak the prepared AudioRecord.
            runCatching { audioRecord?.release() }
            audioRecord = null
            return false
        }

        audioRecord?.startRecording()
        acquireWakeLock()
        createNoiseSuppressor()
        running = true
        paused = false
        _state.value = RecordingState.Recording(0)
        workerThread = Thread(this::recordLoop, "ava-record-loop").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        return true
    }

    private fun prepareAudioRecord(): Boolean {
        val channelConfig =
            if (channels == 2) android.media.AudioFormat.CHANNEL_IN_STEREO
            else android.media.AudioFormat.CHANNEL_IN_MONO
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRateHz, channelConfig, android.media.AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            _error.value = "پیکربندی ضبط در این دستگاه پشتیبانی نمی‌شود"
            return false
        }
        if (!Permissions.hasRecordAudio(context)) {
            _error.value = "برای ضبط، اجازه دسترسی به میکروفون لازم است"
            return false
        }
        val record = try {
            AudioRecord.Builder()
                .setAudioSource(settings.micSource.source)
                .setAudioFormat(
                    android.media.AudioFormat.Builder()
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRateHz)
                        .setChannelMask(channelConfig)
                        .build()
                )
                .setBufferSizeInBytes(minBuffer * 4)
                .build()
        } catch (_: SecurityException) {
            _error.value = "اجازه دسترسی به میکروفون صادر نشده است"
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            _error.value = "میکروفون در دسترس نیست (احتمالاً در حال استفاده توسط برنامه دیگر است)"
            return false
        }
        audioRecord = record
        return true
    }

    private fun prepareEncoder(): Boolean {
        val file = fileManager.newTempFile(settings.format)
        encoder = try {
            when (settings.format) {
                OutputFormat.MP3 -> StreamingMp3Encoder(
                    file.outputStream(), sampleRateHz, channels, settings.bitrate.kbps
                )
                OutputFormat.WAV -> WavStreamWriter(file, sampleRateHz, channels)
                OutputFormat.M4A -> AacStreamEncoder(file, sampleRateHz, channels, settings.bitrate.kbps)
            }
        } catch (t: Throwable) {
            _error.value = "ایجاد رمزگذار صوت ناموفق بود: ${t.message}"
            return false
        }
        val mp3 = encoder as? StreamingMp3Encoder
        if (mp3 != null && !mp3.isValid) {
            _error.value = "موتور MP3 آماده نشد"
            return false
        }
        tempFile = file
        return true
    }

    private fun recordLoop() {
        val pcm = ShortArray(FRAMES_PER_CHUNK * channels)
        var chunkIndex = 0
        try {
            while (running) {
                if (paused) {
                    Thread.sleep(40)
                    continue
                }
                val record = audioRecord ?: break
                val read = record.read(pcm, 0, pcm.size)
                if (read <= 0) {
                    if (read < 0) {
                        _error.value = "ورودی میکروفون قطع شد (کد $read)"
                    }
                    break
                }
                val frames = read / channels
                totalFrames += frames

                // Live level
                _level.value = FftProcessor.rmsLevel(pcm, read)

                // Waveform peaks
                val peak = FftProcessor.peakLevel(pcm, read)
                fullPeaks.add(peak)
                synchronized(displayPeaks) {
                    if (displayPeaks.size >= DISPLAY_PEAKS) displayPeaks.removeFirst()
                    displayPeaks.addLast(peak)
                }
                _livePeaks.value = ArrayList(displayPeaks)

                // FFT bands (every other chunk keeps CPU low)
                if (chunkIndex % FFT_UPDATE_EVERY == 0) {
                    updateMonoWindow(pcm, frames)
                    _bands.value = fftProcessor.computeBands(monoWindow, sampleRateHz, BAND_COUNT)
                }

                // Stream encode to the real output file
                when (val enc = encoder) {
                    is StreamingMp3Encoder -> enc.encode(pcm, frames)
                    is WavStreamWriter -> enc.encode(pcm, read)
                    is AacStreamEncoder -> enc.encode(pcm, frames)
                }

                // Approximate live temp size (~1 Hz)
                if (chunkIndex % 25 == 0) {
                    _liveSizeBytes.value = tempFile?.length() ?: 0L
                    _state.value = RecordingState.Recording(durationMs())
                }
                chunkIndex++
            }
        } catch (t: Throwable) {
            _error.value = "خطای موتور ضبط: ${t.message}"
        } finally {
            if (_error.value != null) {
                // Broken session: clean everything up without producing a file
                releaseResources(deleteTemp = true)
                _state.value = RecordingState.Idle
            }
        }
    }

    private fun updateMonoWindow(pcm: ShortArray, frames: Int) {
        val count = min(frames, FFT_WINDOW)
        if (count < FFT_WINDOW) {
            System.arraycopy(monoWindow, count, monoWindow, 0, FFT_WINDOW - count)
        }
        val base = FFT_WINDOW - count
        for (i in 0 until count) {
            val s = if (channels == 2)
                ((pcm[2 * i].toInt() + pcm[2 * i + 1].toInt()) / 2f)
            else pcm[i].toFloat()
            monoWindow[base + i] = (s / 32768f).coerceIn(-1f, 1f)
        }
    }

    fun pause() {
        if (_state.value is RecordingState.Recording) {
            paused = true
            runCatching { audioRecord?.stop() }
            _state.value = RecordingState.Paused(durationMs())
        }
    }

    fun resume() {
        if (_state.value is RecordingState.Paused) {
            runCatching { audioRecord?.startRecording() }
            paused = false
            _state.value = RecordingState.Recording(durationMs())
        }
    }

    /** Stops and finalizes the real encoded file, producing a preview payload. */
    fun stop(): StoppedRecording? {
        val current = _state.value
        if (current == RecordingState.Idle || current == RecordingState.Preparing) return null
        running = false
        paused = false
        workerThread?.join(2500)
        workerThread = null
        val encoderClosedCleanly = releaseResources(deleteTemp = false)

        val file = tempFile
        tempFile = null
        if (file == null || !file.exists() || file.length() == 0L) {
            _state.value = RecordingState.Idle
            return null
        }
        if (!encoderClosedCleanly || _error.value != null) {
            // The output file could not be finalized; never hand out a broken file.
            runCatching { file.delete() }
            _state.value = RecordingState.Idle
            return null
        }
        val result = StoppedRecording(
            tempPath = file.absolutePath,
            suggestedTitle = autoTitle(),
            durationMs = durationMs(),
            fileSize = file.length(),
            format = settings.format,
            bitrateKbps = settings.bitrate.kbps,
            sampleRateHz = sampleRateHz,
            peaks = downsamplePeaks(fullPeaks, 600),
            bookmarks = _liveBookmarks.value
        )
        _state.value = RecordingState.Idle
        _level.value = 0f
        _bands.value = FloatArray(BAND_COUNT)
        _livePeaks.value = emptyList()
        _lastStopped.value = result
        return result
    }

    /** Cancels the current session and discards all recorded data. */
    fun cancel() {
        running = false
        paused = false
        workerThread?.join(2500)
        workerThread = null
        releaseResources(deleteTemp = true)
        _state.value = RecordingState.Idle
        _level.value = 0f
        _bands.value = FloatArray(BAND_COUNT)
        _livePeaks.value = emptyList()
        _liveBookmarks.value = emptyList()
    }

    fun addBookmark() {
        if (_state.value is RecordingState.Recording || _state.value is RecordingState.Paused) {
            _liveBookmarks.update { current ->
                current + BookmarkMark(timeMs = durationMs(), title = "نشانک ${current.size + 1}")
            }
        }
    }

    fun consumeStopped() {
        _lastStopped.value = null
    }

    fun dismissError() {
        _error.value = null
    }

    private fun releaseResources(deleteTemp: Boolean): Boolean {
        val enc = encoder
        encoder = null
        var encoderOk = true
        try {
            when (enc) {
                is StreamingMp3Encoder -> enc.close()
                is WavStreamWriter -> enc.close()
                is AacStreamEncoder -> enc.close()
                null -> { }
            }
        } catch (t: Throwable) {
            encoderOk = false
            if (_error.value == null) {
                _error.value = "پایان‌دادن فایل صوتی ناموفق بود: ${t.message}"
            }
        }
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        releaseNoiseSuppressor()
        releaseWakeLock()
        if (deleteTemp) {
            tempFile?.delete()
            tempFile = null
        }
        return encoderOk
    }

    private fun acquireWakeLock() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ava:record").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L /* 12h safety cap */)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun createNoiseSuppressor() {
        if (!settings.noiseReduction) return
        val record = audioRecord ?: return
        // Hardware effect creation can throw on some devices; it must never
        // crash the recording session.
        runCatching {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.also { it.enabled = true }
            }
        }
    }

    private fun releaseNoiseSuppressor() {
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
    }

    private fun autoTitle(): String {
        val stamp = java.text.SimpleDateFormat(
            "yyyy-MM-dd_HH-mm", java.util.Locale.US
        ).format(java.util.Date())
        return "AVA_${settings.format.displayName}_$stamp"
    }

    private fun downsamplePeaks(source: List<Float>, target: Int): List<Float> {
        if (source.size <= target) return source
        val out = ArrayList<Float>(target)
        val bucket = source.size.toFloat() / target
        for (i in 0 until target) {
            val from = (i * bucket).toInt()
            val to = max(from + 1, ((i + 1) * bucket).toInt())
            var m = 0f
            for (j in from until min(to, source.size)) m = max(m, source[j])
            out.add(m)
        }
        return out
    }
}
