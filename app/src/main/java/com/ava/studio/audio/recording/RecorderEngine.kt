package com.ava.studio.audio.recording

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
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
import com.ava.studio.domain.model.RecordStateMachine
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

        /** ~5 s of dead input (20 ms retry cadence) before we give up for real. */
        private const val MAX_DEAD_READS = 250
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

    // BUG-004 fix: the recorder never claimed audio focus, so an incoming
    // phone call, alarm or another app's capture did NOT pause the session —
    // the take kept "recording" while the system routed the mic elsewhere
    // (device-dependent silence) and the user was never informed. The engine
    // now holds AUDIOFOCUS_GAIN for the whole session and pauses on any focus
    // loss. Deliberate design: no auto-resume after the loss is gone — the
    // user decides when the take continues.
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                android.util.Log.i("AvaRecorder", "audio focus loss ($change) → pause")
                if (_state.value is RecordingState.Recording) pause()
            }
            // GAIN (also regained after a transient loss) intentionally does
            // NOT auto-resume: resuming a take that silently missed a call
            // segment would corrupt it; pausing is user-visible instead.
        }
    }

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

    /**
     * Starts a real recording session from the device microphone.
     *
     * UX-01 fix: the state machine now has a PREPARING step. It is entered
     * synchronously, so (a) a double-tap on the record button can never run two
     * sessions (the second start() sees PREPARING and is rejected), and (b) the
     * UI shows honest "preparing" feedback while AudioRecord/the encoder are
     * initialized off the main thread.
     */
    fun start(newSettings: RecordSettings): Boolean {
        if (!RecordStateMachine.isLegal(_state.value, RecordStateMachine.Command.START)) return false
        _state.value = RecordStateMachine.transition(
            _state.value, RecordStateMachine.Command.START
        ) ?: return false
        try {
            if (!Permissions.hasRecordAudio(context)) {
                _error.value = "برای ضبط، اجازه دسترسی به میکروفون لازم است"
                _state.value = RecordingState.Idle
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

            if (!prepareAudioRecord()) {
                _state.value = RecordingState.Idle
                return false
            }
            if (!prepareEncoder()) {
                // Encoder failed: do not leak the prepared AudioRecord.
                runCatching { audioRecord?.release() }
                audioRecord = null
                _state.value = RecordingState.Idle
                return false
            }

            audioRecord?.startRecording()
            requestAudioFocus()
            acquireWakeLock()
            createNoiseSuppressor()
            running = true
            paused = false
            _state.value = RecordingState.Recording(0)
            workerThread = Thread(this::recordLoop, "ava-record-loop").apply {
                priority = Thread.MAX_PRIORITY
                start()
            }
            android.util.Log.i("AvaRecorder", "start() ok: rate=$sampleRateHz ch=$channels fmt=${settings.format}")
            return true
        } catch (t: Throwable) {
            // Never leave the machine stuck in PREPARING on an unexpected throw;
            // free every audio resource the partial start may have acquired.
            releaseResources(deleteTemp = true)
            _error.value = "شروع ضبط ناموفق بود: ${t.message}"
            _state.value = RecordingState.Idle
            return false
        }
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
        var deadReads = 0
        try {
            while (running) {
                if (paused) {
                    Thread.sleep(40)
                    continue
                }
                val record = audioRecord ?: break
                val read = record.read(pcm, 0, pcm.size)
                if (read <= 0) {
                    // BUG-001 fix: pause() stops the AudioRecord while this
                    // thread can still be blocked inside read(); that in-flight
                    // call then returns 0 and the old code killed the capture
                    // loop entirely. Every pause → resume session afterwards
                    // silently lost all audio recorded after the resume
                    // (instrumented test recordPauseStopProducesPlayableMp3:
                    // duration=1152 = only the pre-pause segment). A zero or
                    // short read at a pause/stop boundary is expected and
                    // recoverable — only persistent dead input while live is a
                    // real failure.
                    if (paused || !running) continue
                    if (read == AudioRecord.ERROR_DEAD_OBJECT) {
                        // Device-side hiccup: restart capture on the same instance.
                        runCatching { record.startRecording() }
                        continue
                    }
                    if (++deadReads > MAX_DEAD_READS) {
                        android.util.Log.i("AvaRecorder", "recordLoop: input dead after $deadReads empty reads (last=$read)")
                        _error.value =
                            if (read < 0) "ورودی میکروفون قطع شد (کد $read)"
                            else "ورودی میکروفون پاسخ نداد (بدون داده)"
                        break
                    }
                    Thread.sleep(20)
                    continue
                }
                deadReads = 0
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

                // Approximate live temp size (~1 Hz). The write is guarded so the
                // worker can never overwrite a STOPPING/IDLE state set by stop().
                if (chunkIndex % 25 == 0) {
                    _liveSizeBytes.value = tempFile?.length() ?: 0L
                    if (running && !paused) {
                        _state.value = RecordingState.Recording(durationMs())
                    }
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
        if (!RecordStateMachine.isLegal(_state.value, RecordStateMachine.Command.PAUSE)) {
            android.util.Log.i("AvaRecorder", "pause() rejected in state=${_state.value}")
            return
        }
        paused = true
        runCatching { audioRecord?.stop() }
        _state.value = RecordingState.Paused(durationMs())
        android.util.Log.i("AvaRecorder", "pause() ok at ${durationMs()}ms")
    }

    fun resume() {
        if (!RecordStateMachine.isLegal(_state.value, RecordStateMachine.Command.RESUME)) {
            android.util.Log.i("AvaRecorder", "resume() rejected in state=${_state.value}")
            return
        }
        val restart = runCatching { audioRecord?.startRecording() }
        paused = false
        _state.value = RecordingState.Recording(durationMs())
        android.util.Log.i("AvaRecorder", "resume() ok at ${durationMs()}ms restart=${restart.isSuccess}")
    }

    /**
     * Stops and finalizes the real encoded file, producing a preview payload.
     *
     * UX-01 fix: the STOPPING state is entered synchronously, so a rapid
     * double-tap on the stop button is a no-op for the second call and the UI
     * can lock the controls while the file is being finalized.
     */
    fun stop(): StoppedRecording? {
        val current = _state.value
        if (!RecordStateMachine.isLegal(current, RecordStateMachine.Command.STOP)) {
            android.util.Log.i("AvaRecorder", "stop() rejected in state=$current")
            return null
        }
        android.util.Log.i("AvaRecorder", "stop() begin from state=$current")
        running = false
        paused = false
        _state.value = RecordingState.Stopping(
            (current as? RecordingState.Recording)?.elapsedMs
                ?: (current as? RecordingState.Paused)?.elapsedMs ?: 0L
        )
        workerThread?.join(2500)
        workerThread = null
        val encoderClosedCleanly = releaseResources(deleteTemp = false)

        val file = tempFile
        tempFile = null
        if (file == null || !file.exists() || file.length() == 0L) {
            android.util.Log.i("AvaRecorder", "stop() -> null: temp file missing/empty")
            _state.value = RecordingState.Idle
            return null
        }
        if (!encoderClosedCleanly || _error.value != null) {
            // The output file could not be finalized; never hand out a broken file.
            android.util.Log.i("AvaRecorder", "stop() -> null: encoder not closed cleanly (encoderOk=$encoderClosedCleanly, error=${_error.value})")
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
        android.util.Log.i("AvaRecorder", "stop() ok: durationMs=${result.durationMs} bytes=${result.fileSize}")
        _state.value = RecordingState.Idle
        _level.value = 0f
        _bands.value = FloatArray(BAND_COUNT)
        _livePeaks.value = emptyList()
        _lastStopped.value = result
        return result
    }

    /** Cancels the current session and discards all recorded data. */
    fun cancel() {
        val current = _state.value
        if (!RecordStateMachine.isLegal(current, RecordStateMachine.Command.CANCEL)) {
            android.util.Log.i("AvaRecorder", "cancel() rejected in state=$current")
            return
        }
        android.util.Log.i("AvaRecorder", "cancel() begin from state=$current")
        running = false
        paused = false
        // Guard guarantees Recording|Paused here, so entering STOPPING first
        // keeps a concurrent cancel()/stop() a safe no-op.
        _state.value = RecordingState.Stopping(
            (current as? RecordingState.Recording)?.elapsedMs
                ?: (current as? RecordingState.Paused)?.elapsedMs ?: 0L
        )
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
        abandonAudioFocus()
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

    /**
     * BUG-004: claim continuous audio focus for the capture session. Denial is
     * not fatal (the user explicitly asked to record) but the listener stays
     * registered either way, so a later focus holder still pauses us.
     */
    private fun requestAudioFocus() {
        val am = audioManager ?: return
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .setWillPauseWhenDucked(true)
            .build()
            .also { focusRequest = it }
        val granted = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        android.util.Log.i("AvaRecorder", "audio focus requested: granted=$granted")
    }

    /** Release the session focus once the file is finalized or discarded. */
    private fun abandonAudioFocus() {
        val req = focusRequest ?: return
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
        focusRequest = null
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
