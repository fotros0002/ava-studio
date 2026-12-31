package com.ava.studio.playback

import android.content.ComponentName
import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ava.studio.audio.encoding.AacStreamEncoder
import com.ava.studio.audio.encoding.StreamEncoderFactory
import com.ava.studio.audio.encoding.StreamingMp3Encoder
import com.ava.studio.audio.encoding.WavStreamWriter
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.core.common.PlaybackErrorMapper
import com.ava.studio.domain.model.AudioFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * P0-A acceptance scenarios F/G/J of Issue #7, played through the REAL
 * production path — no mocks:
 *  - fixtures are real audio files encoded by the app's own production
 *    encoders (MP3 via LAME/JNI, WAV, M4A via MediaCodec AAC) and a real
 *    OGG-Opus container generated on-device with MediaCodec+MediaMuxer
 *    (the same codec/container as the owner's imported .oga files);
 *  - playback runs through MediaController -> PlaybackService (Media3
 *    MediaSessionService + ExoPlayer), exactly what Home/Files use;
 *  - a deleted file must surface a clear Persian error and the player must
 *    recover — never a crash or a silent stop.
 */
@RunWith(AndroidJUnit4::class)
class PlaybackInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val looperThread = HandlerThread("ava-playback-test").apply { start() }
    private val handler = Handler(looperThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Runs [block] on the app MAIN looper and waits for its result. */
    private fun <T> onMain(block: () -> T): T = onLooperImpl(mainHandler, block)

    /** Runs [block] on the auxiliary test looper and waits for its result. */
    private fun <T> onLooper(block: () -> T): T = onLooperImpl(handler, block)

    private fun <T> onLooperImpl(h: Handler, block: () -> T): T {
        val latch = CountDownLatch(1)
        var result: Result<T>? = null
        h.post {
            result = runCatching(block)
            latch.countDown()
        }
        if (!latch.await(20, TimeUnit.SECONDS)) {
            throw AssertionError("looper task timed out")
        }
        return result!!.getOrThrow()
    }

    /** State signals fed by Player.Listener callbacks (dispatched on the looper). */
    private class Signals : Player.Listener {
        val ready = CountDownLatch(1)
        val playing = CountDownLatch(1)
        val error = CountDownLatch(1)
        @Volatile var lastError: PlaybackException? = null

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) ready.countDown()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) playing.countDown()
        }

        override fun onPlayerError(error: PlaybackException) {
            lastError = error
            this.error.countDown()
        }
    }

    /**
     * Connects a MediaController WITHOUT deadlocking.
     *
     * The previous implementation ran `buildAsync().get(15s)` on the
     * auxiliary HandlerThread — Media3 then used THAT thread's looper as the
     * controller's application looper and posted the connection result to it,
     * but the thread was blocked inside `get()`: the future stayed PENDING and
     * the test timed out (CI run 52548288377). Building on a looper-less
     * thread makes Media3 deliver on the app MAIN looper, which stays free;
     * every subsequent controller call goes through [onMain].
     */
    private fun connect(): MediaController {
        val latch = CountDownLatch(1)
        var built: MediaController? = null
        var failure: Exception? = null
        Thread {
            try {
                built = MediaController.Builder(
                    context,
                    SessionToken(
                        context,
                        ComponentName(context, com.ava.studio.audio.playback.PlaybackService::class.java)
                    )
                ).buildAsync().get(15, TimeUnit.SECONDS)
            } catch (e: Exception) {
                failure = e
            }
            latch.countDown()
        }.apply {
            name = "ava-mc-connect"
            start()
        }
        if (!latch.await(20, TimeUnit.SECONDS)) {
            throw AssertionError("MediaController connect timed out (future still pending)")
        }
        failure?.let { throw it }
        return built!!
    }

    private fun release(controller: MediaController) {
        runCatching { onMain { controller.release() } }
    }

    // ---------- real fixtures via the app's production encoders ----------

    /** ~2 s of a 440 Hz tone, 48 kHz mono PCM16 — real waveform, not silence. */
    private fun tone(seconds: Double = 2.0, sampleRateHz: Int = 48_000): ShortArray {
        val n = (seconds * sampleRateHz).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            out[i] = (3800.0 * kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sampleRateHz)).toInt().toShort()
        }
        return out
    }

    private fun encodeWithProductionEncoder(format: AudioFormat, file: File, pcm: ShortArray) {
        val encoder = StreamEncoderFactory.create(file, format, 48_000, 1, 128)
        encoder.use {
            when (it) {
                is StreamingMp3Encoder -> it.encode(pcm, pcm.size)
                is WavStreamWriter -> it.encode(pcm, pcm.size)
                is AacStreamEncoder -> {
                    // Feed exactly like the production recorder does
                    // (RecorderEngine.recordLoop: 2048-frame chunks) — the
                    // app's real AAC contract. A single 96 k-frame call is a
                    // pattern no production path uses, and on the API-30
                    // emulator its C2 AAC encoder emitted a nondeterministic
                    // stub for it (identical 3232-byte files in runs
                    // 52548288377 and 52594270284) regardless of internal
                    // backpressure handling.
                    val chunk = 2048
                    var offset = 0
                    while (offset < pcm.size) {
                        val n = minOf(chunk, pcm.size - offset)
                        val block = ShortArray(n)
                        System.arraycopy(pcm, offset, block, 0, n)
                        it.encode(block, n)
                        offset += n
                    }
                    it.flush()
                }
                else -> error("unexpected encoder $it")
            }
        }
        assertTrue(
            "fixture ${file.name} produced no data (${file.length()} bytes)",
            file.length() > 4_000
        )
    }

    /** Real Opus-in-Ogg container via MediaCodec + MediaMuxer(MUXER_OUTPUT_OGG). */
    private fun generateOggOpus(file: File, pcm: ShortArray, sampleRate: Int = 48_000) {
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, 1)
            format.setInteger(MediaFormat.KEY_BIT_RATE, 24_000)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            var track = -1
            var muxerStarted = false
            val info = MediaCodec.BufferInfo()
            var idx = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        buf.clear()
                        buf.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        val capacityShorts = buf.remaining() / 2
                        val n = minOf(capacityShorts, pcm.size - idx)
                        for (i in 0 until n) buf.putShort(pcm[idx + i])
                        val ptsUs = idx * 1_000_000L / sampleRate
                        val flags =
                            if (idx + n >= pcm.size) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                        codec.queueInputBuffer(inIdx, 0, n * 2, ptsUs, flags)
                        idx += n
                        if (idx >= pcm.size) inputDone = true
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        val data = codec.getOutputBuffer(outIdx)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxerStarted) {
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            muxer.writeSampleData(track, data, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            codec.stop()
            if (muxerStarted) muxer.stop()
        } finally {
            codec.release()
            muxer.release()
        }
        assertTrue(
            "OGG fixture produced no data (${file.length()} bytes)",
            file.length() > 1_000
        )
    }

    private fun fixturesDir(): File =
        File(context.cacheDir, "playback_fixtures").apply { mkdirs() }

    private fun buildAllFixtures(): Map<AudioFormat, File> {
        val dir = fixturesDir()
        val pcm = tone()
        val mp3 = File(dir, "tone.mp3").also { encodeWithProductionEncoder(AudioFormat.MP3, it, pcm) }
        val wav = File(dir, "tone.wav").also { encodeWithProductionEncoder(AudioFormat.WAV, it, pcm) }
        val m4a = File(dir, "tone.m4a").also { encodeWithProductionEncoder(AudioFormat.M4A, it, pcm) }
        val ogg = File(dir, "tone.ogg").also { generateOggOpus(it, pcm) }
        return mapOf(
            AudioFormat.MP3 to mp3,
            AudioFormat.WAV to wav,
            AudioFormat.M4A to m4a,
            AudioFormat.OGG to ogg
        )
    }

    // ---------- tests ----------

    @Test
    fun a_productionEncodersProduceDecodableAudio() {
        val fixtures = buildAllFixtures()
        val decoder = AudioDecoder(context)
        fixtures.forEach { (format, file) ->
            val decoded = runBlocking { decoder.decode(file.absolutePath) }
            assertTrue(
                "$format fixture decodes to wrong duration: ${decoded.durationMs}ms",
                decoded.durationMs in 1_400..3_200
            )
            assertEquals("decoded sample rate wrong for $format", 48_000, decoded.sampleRate)
            decoded.pcmFile.delete()
        }
    }

    @Test
    fun b_playbackServicePlaysMp3WavM4aAndOggThroughRealPath() {
        val fixtures = buildAllFixtures()
        fixtures.forEach { (format, file) ->
            val controller = connect()
            val signals = Signals()
            onMain { controller.addListener(signals) }
            onMain {
                controller.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                controller.prepare()
                controller.play()
            }
            assertTrue(
                "$format never reached READY within 15s (file=${file.length()}B)",
                signals.ready.await(15, TimeUnit.SECONDS)
            )
            assertTrue("$format never started playing within 8s", signals.playing.await(8, TimeUnit.SECONDS))
            // Poll until playback demonstrably advances instead of a fixed
            // 1.2 s window: a loaded CI emulator can spend well over a second
            // on codec init + first render before the position starts moving
            // (CI run 52556364450 saw 70 ms after 1.2 s; the identical commit
            // passed the same test in the PR run). The requirement is
            // unchanged — playback must genuinely advance — the budget just
            // fits the environment.
            var advancedPosition = -1L
            var waitedMs = 0L
            while (waitedMs < 20_000) {
                val p = onMain { controller.currentPosition }
                if (p > 400) {
                    advancedPosition = p
                    break
                }
                Thread.sleep(250)
                waitedMs += 250
            }
            assertTrue(
                "$format playback position did not advance within 20s of playing",
                advancedPosition > 400
            )
            assertNull("$format produced a playback error", signals.lastError)
            release(controller)
        }
    }

    @Test
    fun c_deletedFileSurfacesPersianErrorAndPlayerRecoversWithoutCrash() {
        val pcm = tone()
        val wav = File(fixturesDir(), "recovery.wav").also {
            encodeWithProductionEncoder(AudioFormat.WAV, it, pcm)
        }
        val missing = File(context.cacheDir, "deleted_${System.currentTimeMillis()}.mp3").absolutePath

        val controller = connect()
        val failing = Signals()
        onMain { controller.addListener(failing) }
        onMain {
            controller.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(missing))))
            controller.prepare()
        }
        assertTrue("missing file never surfaced a playback error", failing.error.await(15, TimeUnit.SECONDS))
        assertEquals(
            "expected FILE_NOT_FOUND for a deleted local file",
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            failing.lastError!!.errorCode
        )
        val mapped = PlaybackErrorMapper.messageFor(failing.lastError!!)
        assertTrue(
            "mapped error must tell the user the file was not found, got: $mapped",
            mapped.contains("پیدا نشد")
        )

        // The player must recover and play a valid file afterwards (no crash, no dead service).
        val recovering = Signals()
        onMain { controller.addListener(recovering) }
        onMain {
            controller.setMediaItem(MediaItem.fromUri(Uri.fromFile(wav)))
            controller.prepare()
            controller.play()
        }
        assertTrue("player did not recover after an error", recovering.ready.await(15, TimeUnit.SECONDS))
        assertTrue("player did not play after recovery", recovering.playing.await(8, TimeUnit.SECONDS))
        release(controller)
    }
}
