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
) : StreamingAudioEncoder {

    private val stream: OutputStream = FileOutputStream(file)
    private var dataBytes = 0L

    init {
        // Header placeholder (patched on close)
        val header = ByteArray(44)
        stream.write(header)
    }

    override fun encode(interleavedPcm: ShortArray, count: Int) {
        if (count <= 0) return
        // count = samples per channel; a WAV stores every interleaved short.
        // BUGFIX (QA 2026-12-14): the split manager used to pass frames while
        // the recorder passed raw shorts — stereo WAV splits silently wrote
        // half the samples. The shared contract fixes the semantics: frames.
        val shorts = count * channels
        val bytes = ByteArray(shorts * 2)
        for (i in 0 until shorts) {
            bytes[2 * i] = (interleavedPcm[i].toInt() and 0xFF).toByte()
            bytes[2 * i + 1] = ((interleavedPcm[i].toInt() shr 8) and 0xFF).toByte()
        }
        stream.write(bytes)
        dataBytes += bytes.size
    }

    override fun close() {
        // The FileOutputStream must be closed BEFORE patching the RIFF header
        // (QA fix: the stream used to leak — one FD per recording).
        stream.close()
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
) : StreamingAudioEncoder {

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

    private companion object {
        const val MAX_INPUT_RETRIES = 40 // ~600ms worst case before giving up
    }

    override fun encode(interleavedPcm: ShortArray, samplesPerChannel: Int) {
        if (ended) return
        val frames = samplesPerChannel
        val byteSize = frames * channels * 2
        // QA fix: when the codec is momentarily busy the input buffer used to be
        // dropped silently, losing real audio. Retry (bounded) until queued.
        var inputIndex = codec.dequeueInputBuffer(10_000L)
        var attempts = 0
        while (inputIndex < 0 && attempts < MAX_INPUT_RETRIES) {
            Thread.sleep(5)
            attempts++
            inputIndex = codec.dequeueInputBuffer(10_000L)
        }
        if (inputIndex < 0) {
            throw IllegalStateException("AAC codec input starved (no buffer in ${attempts * 10}ms)")
        }
        val buffer = codec.getInputBuffer(inputIndex)!!
        if (byteSize > buffer.capacity()) {
            throw IllegalStateException("PCM chunk larger than codec input buffer")
        }
        buffer.clear()
        val shortBuf = buffer.asShortBuffer()
        shortBuf.put(interleavedPcm, 0, frames * channels)
        val ptsUs = framesFed * 1_000_000L / sampleRateHz
        framesFed += frames
        codec.queueInputBuffer(inputIndex, 0, byteSize, ptsUs, 0)
        drain(false)
    }

    fun flush() {
        if (ended) return
        var inputIndex = codec.dequeueInputBuffer(50_000L)
        var attempts = 0
        while (inputIndex < 0 && attempts < MAX_INPUT_RETRIES) {
            Thread.sleep(5)
            attempts++
            inputIndex = codec.dequeueInputBuffer(50_000L)
        }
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

    private fun drain(final: Boolean) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (final) 10_000L else 0L)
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
}

/** Chooses the correct streaming encoder for the requested output format. */
object StreamEncoderFactory {
    fun create(
        file: File,
        format: com.ava.studio.domain.model.AudioFormat,
        sampleRateHz: Int,
        channels: Int,
        bitrateKbps: Int
    ): StreamingAudioEncoder = when (format) {
        com.ava.studio.domain.model.AudioFormat.OGG ->
            StreamingOggEncoder(file.outputStream(), sampleRateHz, channels, bitrateKbps)
        com.ava.studio.domain.model.AudioFormat.MP3 ->
            StreamingMp3Encoder(file.outputStream(), sampleRateHz, channels, bitrateKbps)
        com.ava.studio.domain.model.AudioFormat.WAV ->
            WavStreamWriter(file, sampleRateHz, channels)
        com.ava.studio.domain.model.AudioFormat.M4A ->
            AacStreamEncoder(file, sampleRateHz, channels, bitrateKbps)
    }
}

/**
 * Common streaming-encoder contract (task requirement): the split manager and
 * the recorder call any format encoder through this single interface, so
 * adding a new format only means one new implementation + one factory branch.
 * Input: interleaved PCM16; output: encoded bytes streamed to the target.
 */
interface StreamingAudioEncoder : AutoCloseable {
    /** @param interleavedPcm frames * channels samples; @param samplesPerChannel frames */
    fun encode(interleavedPcm: ShortArray, samplesPerChannel: Int)

    /** False when the native encoder failed to initialise (MP3/OGG); others are always valid. */
    val isValid: Boolean get() = true
}
