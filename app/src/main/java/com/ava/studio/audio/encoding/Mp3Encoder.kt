package com.ava.studio.audio.encoding

import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * JNI bridge to libmp3lame (LAME 3.100, LGPL) built with the Android NDK.
 * Produces real MP3 streams (CBR) — not a renamed container.
 */
object Mp3Encoder {

    @Volatile
    private var libraryAvailable = true

    init {
        try {
            System.loadLibrary("ava_mp3")
        } catch (t: Throwable) {
            libraryAvailable = false
        }
    }

    val isAvailable: Boolean get() = libraryAvailable

    /** Returns native handle (0 on failure). */
    external fun nativeInit(sampleRateHz: Int, channels: Int, bitrateKbps: Int): Long

    /**
     * Encodes interleaved PCM16.
     * @param pcm interleaved samples (frames * channels)
     * @param samplesPerChannel number of frames
     * @param out destination buffer (>= 7200 + 1.25 * frames * bitrate / sampleRate bytes)
     * @return number of bytes written to [out], 0 when buffered, -1 on error
     */
    external fun nativeEncode(handle: Long, pcm: ShortArray, samplesPerChannel: Int, out: ByteArray): Int

    external fun nativeFlush(handle: Long, out: ByteArray): Int

    external fun nativeClose(handle: Long)
}

/**
 * Streaming wrapper writing a real .mp3 file incrementally (long-recording safe).
 *
 * QA fix: native encode/flush errors are no longer silently ignored (which used to
 * produce truncated files); they raise [IllegalStateException] so the recorder
 * treats the session as broken and discards the temp file instead of saving it.
 * All native entry points are synchronized — a stop() racing the worker thread can
 * no longer touch the native handle concurrently.
 */
class StreamingMp3Encoder(
    private val output: OutputStream,
    sampleRateHz: Int,
    channels: Int,
    bitrateKbps: Int
) : StreamingAudioEncoder {

    private var handle: Long = Mp3Encoder.nativeInit(sampleRateHz, channels, bitrateKbps)
    private val outBuffer = ByteArray(72 * 1024)
    val bytesWritten = AtomicLong(0)
    override val isValid: Boolean get() = handle != 0L

    @Synchronized
    override fun encode(interleavedPcm: ShortArray, samplesPerChannel: Int) {
        if (handle == 0L) throw IllegalStateException("MP3 encoder not initialised")
        val written = Mp3Encoder.nativeEncode(handle, interleavedPcm, samplesPerChannel, outBuffer)
        if (written > 0) {
            output.write(outBuffer, 0, written)
            bytesWritten.addAndGet(written.toLong())
        } else if (written < 0) {
            throw IllegalStateException("MP3 native encode failed (code $written)")
        }
    }

    @Synchronized
    fun flush() {
        if (handle == 0L) return
        var safety = 0
        while (true) {
            val written = Mp3Encoder.nativeFlush(handle, outBuffer)
            if (written > 0) {
                output.write(outBuffer, 0, written)
                bytesWritten.addAndGet(written.toLong())
            } else if (written == 0) {
                break
            } else {
                throw IllegalStateException("MP3 native flush failed (code $written)")
            }
            // Guard against an unexpected never-draining flush loop.
            if (++safety > 64) {
                throw IllegalStateException("MP3 flush did not terminate")
            }
        }
        output.flush()
    }

    @Synchronized
    override fun close() {
        if (handle == 0L) return
        var flushError: Throwable? = null
        try {
            flush()
        } catch (t: Throwable) {
            // Still release the native handle; the caller decides about the file.
            flushError = t
        } finally {
            runCatching { Mp3Encoder.nativeClose(handle) }
            handle = 0L
        }
        flushError?.let { throw it }
    }
}
