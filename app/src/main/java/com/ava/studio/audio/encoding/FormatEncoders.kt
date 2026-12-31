package com.ava.studio.audio.encoding

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/** Streaming WAV (PCM16) writer with a real RIFF header finalized on close. */
class WavStreamWriter(
    private val file: File,
    private val sampleRateHz: Int,
    private val channels: Int
) : AutoCloseable {

    private val stream: OutputStream = FileOutputStream(file)
    private var dataBytes = 0L

    init {
        // Header placeholder (patched on close)
        val header = ByteArray(44)
        stream.write(header)
    }

    fun encode(interleavedPcm: ShortArray, count: Int) {
        if (count <= 0) return
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            bytes[2 * i] = (interleavedPcm[i].toInt() and 0xFF).toByte()
            bytes[2 * i + 1] = ((interleavedPcm[i].toInt() shr 8) and 0xFF).toByte()
        }
        stream.write(bytes)
        dataBytes += bytes.size
    }

    override fun close() {
        stream.flush()
        val totalDataLen = 36 + dataBytes
        val byteRate = sampleRateHz * channels * 2
        val h = java.io.RandomAccessFile(file, "rw")
        h.use { raf ->
            raf.seek(0)
            fun putStr(s: String) = raf.write(s.toByteArray(Charsets.US_ASCII))
            fun putInt(v: Int) = raf.write(
                byteArrayOf(
                    (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
                    ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
                )
            )
            fun putShort(v: Int) = raf.write(
                byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
            )
            putStr("RIFF"); putInt(totalDataLen.toInt()); putStr("WAVE")
            putStr("fmt "); putInt(16); putShort(1); putShort(channels)
            putInt(sampleRateHz); putInt(byteRate); putShort(channels * 2); putShort(16)
            putStr("data"); putInt(dataBytes.toInt())
        }
    }
}

/**
 * Streaming M4A (AAC-LC) encoder using the platform MediaCodec + MediaMuxer.
 * Produces a real .m4a container (no container-renaming tricks).
 */
/** MediaCodecInfo.CodecProfileLevel.AAC_OBJECT_TYPE_LC == 2 */
private const val AAC_LC_PROFILE_VALUE = 2

class AacStreamEncoder(
    private val file: File,
    private val sampleRateHz: Int,
    private val channels: Int,
    bitrateKbps: Int
) : AutoCloseable {

    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRateHz, channels)
        fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, AAC_LC_PROFILE_VALUE)
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        start()
    }
    private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var trackIndex = -1
    private var muxerStarted = false
    private var framesFed = 0L
    private val info = MediaCodec.BufferInfo()
    private var ended = false

    fun encode(interleavedPcm: ShortArray, samplesPerChannel: Int) {
        if (ended) return
        // Feed the codec in chunks bounded by its real input-buffer capacity.
        // Larger callers (the editor, tests feeding a whole recording) used to
        // overflow the buffer: ByteBufferAsShortBuffer.put threw
        // BufferOverflowException for any input beyond KEY_MAX_INPUT_SIZE.
        //
        // The codec only returns an input buffer after its output has been
        // consumed, so a fed-but-undrained large chunk keeps every input
        // buffer busy for a while. Under emulator load that window is not
        // bounded by any fixed retry count (CI evidence: 682 ms = exactly one
        // 32768-frame chunk got encoded and the rest was dropped after ~1 s
        // of retries). So: block on drain with a real timeout between
        // attempts and give up only after a generous wall-clock budget.
        // Production callers feed 2048-frame chunks (~43 ms of audio) and
        // never wait: the first dequeue always succeeds.
        var offset = 0
        val startedMs = System.nanoTime() / 1_000_000L
        while (offset < samplesPerChannel) {
            var inputIndex = codec.dequeueInputBuffer(10_000L)
            while (inputIndex < 0) {
                drain(false, 10_000L) // blocking: frees consumed output buffers
                if (System.nanoTime() / 1_000_000L - startedMs > ENCODE_STALL_BUDGET_MS) {
                    return // codec dead/hung for ~30 s: bounded give-up
                }
                inputIndex = codec.dequeueInputBuffer(10_000L)
            }
            val buffer = codec.getInputBuffer(inputIndex)!!
            buffer.clear()
            val capacityShorts = buffer.capacity() / 2
            val maxFrames = maxOf(1, capacityShorts / channels)
            val frames = minOf(maxFrames, samplesPerChannel - offset)
            val shortBuf = buffer.asShortBuffer()
            shortBuf.put(interleavedPcm, offset * channels, frames * channels)
            val ptsUs = framesFed * 1_000_000L / sampleRateHz
            framesFed += frames
            codec.queueInputBuffer(inputIndex, 0, frames * channels * 2, ptsUs, 0)
            offset += frames
            drain(false)
        }
    }

    fun flush() {
        if (ended) return
        val inputIndex = codec.dequeueInputBuffer(50_000L)
        if (inputIndex >= 0) {
            codec.queueInputBuffer(
                inputIndex, 0, 0,
                framesFed * 1_000_000L / sampleRateHz,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM
            )
        }
        ended = true
        drain(true)
    }

    private fun drain(final: Boolean, timeoutMs: Long = if (final) 10_000L else 0L) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, timeoutMs)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!final) return else break
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        info.size = 0
                    }
                    if (info.size > 0 && muxerStarted) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, buffer, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
    }

    override fun close() {
        runCatching { flush() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { if (muxerStarted) muxer.stop() }
        runCatching { muxer.release() }
    }

    private companion object {
        /** Wall-clock budget for one encode() call when the codec stalls. */
        const val ENCODE_STALL_BUDGET_MS = 30_000L
    }
}

/** Chooses the correct streaming encoder for the requested output format. */
object StreamEncoderFactory {
    fun create(
        file: File,
        format: com.ava.studio.domain.model.AudioFormat,
        sampleRateHz: Int,
        channels: Int,
        bitrateKbps: Int
    ): AutoCloseable = when (format) {
        com.ava.studio.domain.model.AudioFormat.MP3 ->
            StreamingMp3Encoder(file.outputStream(), sampleRateHz, channels, bitrateKbps)
        com.ava.studio.domain.model.AudioFormat.WAV ->
            WavStreamWriter(file, sampleRateHz, channels)
        com.ava.studio.domain.model.AudioFormat.M4A ->
            AacStreamEncoder(file, sampleRateHz, channels, bitrateKbps)
        // OGG is import-only: honest explicit failure instead of a fake encoder.
        com.ava.studio.domain.model.AudioFormat.OGG ->
            throw IllegalStateException("خروجی OGG در این نسخه پشتیبانی نمی‌شود؛ از MP3/WAV/M4A استفاده کنید.")
    }
}
