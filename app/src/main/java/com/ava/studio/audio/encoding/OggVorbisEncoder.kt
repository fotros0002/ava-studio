package com.ava.studio.audio.encoding

import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * JNI bridge to the real OGG/Vorbis encoder (vendored libogg 1.3.5 +
 * libvorbis 1.3.7, built with the Android NDK into libava_ogg.so).
 * Produces genuine OGG containers with the Vorbis codec — never a renamed
 * MP3. Bitrate is nominal ABR: Vorbis is inherently VBR, so the configured
 * value is a quality guide, not a guaranteed constant.
 */
object OggVorbisEncoder {

    @Volatile
    private var libraryAvailable = true

    init {
        try {
            System.loadLibrary("ava_ogg")
        } catch (t: Throwable) {
            libraryAvailable = false
        }
    }

    val isAvailable: Boolean get() = libraryAvailable

    /** Returns native handle (0 on failure). */
    external fun nativeInit(sampleRateHz: Int, channels: Int, bitrateKbps: Int): Long

    /**
     * Encodes interleaved PCM16. Emits OGG header pages with the first call.
     * @param pcm interleaved samples (frames * channels)
     * @param samplesPerChannel number of frames
     * @param out destination buffer (>= one OGG page; 256 KiB is plenty)
     * @return number of bytes written to [out], 0 when buffered, -1 on error
     */
    external fun nativeEncode(handle: Long, pcm: ShortArray, samplesPerChannel: Int, out: ByteArray): Int

    /**
     * Finalizes the stream (EOS page) and drains remaining bytes.
     * Call repeatedly until it returns 0.
     */
    external fun nativeFlush(handle: Long, out: ByteArray): Int

    external fun nativeClose(handle: Long)
}

/**
 * Streaming wrapper writing a real .ogg file incrementally (long-recording
 * safe). The 256 KiB output buffer comfortably fits the largest OGG page
 * sequence one encode/flush round can emit (header pages ≈ 4 KiB, data
 * pages ≤ 64 KiB each).
 *
 * Native encode/flush errors raise [IllegalStateException] so callers treat
 * the session as broken instead of saving a truncated file. All native entry
 * points are synchronized against stop() racing the worker thread.
 */
class StreamingOggEncoder(
    private val output: OutputStream,
    sampleRateHz: Int,
    channels: Int,
    bitrateKbps: Int
) : StreamingAudioEncoder {

    private var handle: Long = OggVorbisEncoder.nativeInit(sampleRateHz, channels, bitrateKbps)
    private val outBuffer = ByteArray(256 * 1024)
    val bytesWritten = AtomicLong(0)
    override val isValid: Boolean get() = handle != 0L

    @Synchronized
    override fun encode(interleavedPcm: ShortArray, samplesPerChannel: Int) {
        if (handle == 0L) throw IllegalStateException("OGG encoder not initialised")
        val written = OggVorbisEncoder.nativeEncode(handle, interleavedPcm, samplesPerChannel, outBuffer)
        if (written > 0) {
            output.write(outBuffer, 0, written)
            bytesWritten.addAndGet(written.toLong())
        } else if (written < 0) {
            throw IllegalStateException("OGG native encode failed (code $written)")
        }
    }

    @Synchronized
    fun flush() {
        if (handle == 0L) return
        var safety = 0
        while (true) {
            val written = OggVorbisEncoder.nativeFlush(handle, outBuffer)
            if (written > 0) {
                output.write(outBuffer, 0, written)
                bytesWritten.addAndGet(written.toLong())
            } else if (written == 0) {
                break
            } else {
                throw IllegalStateException("OGG native flush failed (code $written)")
            }
            // Guard against an unexpected never-draining flush loop.
            if (++safety > 1024) {
                throw IllegalStateException("OGG flush did not terminate")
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
            runCatching { OggVorbisEncoder.nativeClose(handle) }
            handle = 0L
        }
        flushError?.let { throw it }
    }
}
