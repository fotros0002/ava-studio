package com.ava.studio.audio.processing

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.ava.studio.core.common.TimeUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Real PCM decoder used by the editor and importer.
 * MP3 / M4A via MediaCodec, WAV parsed directly.
 * Output: 16-bit little-endian interleaved PCM in a temp file + waveform peaks.
 */
@Singleton
class AudioDecoder @Inject constructor(
    @ApplicationContext private val context: Context
) {

    data class Decoded(
        val pcmFile: File,
        val sampleRate: Int,
        val channels: Int,
        val durationMs: Long,
        val peaks: List<Float>
    )

    suspend fun decode(
        sourcePath: String,
        onProgress: (Float) -> Unit = {}
    ): Decoded = withContext(Dispatchers.IO) {
        if (sourcePath.endsWith(".wav", ignoreCase = true)) {
            decodeWav(sourcePath, onProgress)
        } else {
            decodeWithMediaCodec(sourcePath, onProgress)
        }
    }

    /** Always decode through MediaCodec for transcription so large WAV files are streamed, not readBytes() into RAM. */
    suspend fun decodeForTranscription(
        sourcePath: String,
        onProgress: (Float) -> Unit = {}
    ): Decoded = withContext(Dispatchers.IO) { decodeWithMediaCodec(sourcePath, onProgress) }

    private fun newTempPcm(): File =
        File(context.cacheDir, "pcm_${System.currentTimeMillis()}.tmp")

    // ---------- WAV ----------

    private fun decodeWav(path: String, onProgress: (Float) -> Unit): Decoded {
        val input = File(path)
        val bytes = input.readBytes()
        // Parse RIFF chunks
        var offset = 12 // skip RIFF header + WAVE
        var channels = 1
        var sampleRate = 44100
        var bitsPerSample = 16
        var dataOffset = -1
        var dataLength = 0L
        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = readIntLE(bytes, offset + 4)
            if (chunkId == "fmt ") {
                channels = readShortLE(bytes, offset + 10)
                sampleRate = readIntLE(bytes, offset + 12)
                bitsPerSample = readShortLE(bytes, offset + 22)
            } else if (chunkId == "data") {
                dataOffset = offset + 8
                dataLength = if (chunkSize > 0) chunkSize.toLong() else (bytes.size - dataOffset).toLong()
            }
            offset += 8 + chunkSize + (chunkSize % 2)
        }
        require(dataOffset > 0) { "Invalid WAV file" }

        val out = newTempPcm()
        val stream = BufferedOutputStream(FileOutputStream(out), 1 shl 16)
        var frames = 0L
        val bytesPerSample = bitsPerSample / 8
        val frameBytes = channels * bytesPerSample
        val end = min(dataOffset + dataLength, bytes.size.toLong()).toInt()
        var i = dataOffset
        while (i + frameBytes <= end) {
            for (c in 0 until channels) {
                val sample = when (bitsPerSample) {
                    8 -> ((bytes[i + c].toInt() - 128) shl 8)
                    16 -> readShortLE(bytes, i + c * 2)
                    24 -> bytes[i + c * 3].toInt() or
                        (bytes[i + c * 3 + 1].toInt() shl 8) or
                        (bytes[i + c * 3 + 2].toInt() shl 16)
                    32 -> (readIntLE(bytes, i + c * 4) shr 16)
                    else -> 0
                }.toShort()
                stream.write(sample.toInt() and 0xFF)
                stream.write((sample.toInt() shr 8) and 0xFF)
            }
            frames++
            if (frames % (sampleRate * 5L) == 0L) {
                onProgress((i - dataOffset).toFloat() / (end - dataOffset).toFloat())
            }
            i += frameBytes
        }
        stream.close()
        val peaks = peaksFromPcmFile(out, sampleRate, channels, frames, 1200)
        return Decoded(out, sampleRate, channels, frames * 1000L / sampleRate, peaks)
    }

    // ---------- MP3 / M4A via MediaCodec ----------

    private fun decodeWithMediaCodec(path: String, onProgress: (Float) -> Unit): Decoded {
        val extractor = MediaExtractor()
        extractor.setDataSource(path)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (t in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(t)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                trackIndex = t
                format = f
                break
            }
        }
        require(trackIndex >= 0 && format != null) { "No audio track found" }
        extractor.selectTrack(trackIndex)
        val mime = format!!.getString(MediaFormat.KEY_MIME)!!
        val totalUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else 0L

        var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44100
        var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else 1

        val decoder = MediaCodec.createDecoderByType(mime)
        decoder.configure(format, null, null, 0)
        decoder.start()

        val out = newTempPcm()
        val stream = BufferedOutputStream(FileOutputStream(out), 1 shl 16)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var frames = 0L

        while (!outputDone) {
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(10_000L)
                if (inIndex >= 0) {
                    val buffer = decoder.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(
                            inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outIndex = decoder.dequeueOutputBuffer(info, 10_000L)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = decoder.outputFormat
                    sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                outIndex >= 0 -> {
                    val buffer = decoder.getOutputBuffer(outIndex)!!
                    val chunk = ByteArray(info.size)
                    buffer.position(info.offset)
                    buffer.get(chunk)
                    stream.write(chunk)
                    frames += info.size / (2L * channels)
                    if (totalUs > 0) onProgress((info.presentationTimeUs.toFloat() / totalUs))
                    decoder.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputDone = true
                    }
                }
            }
        }
        stream.close()
        decoder.stop()
        decoder.release()
        extractor.release()
        onProgress(1f)
        val peaks = peaksFromPcmFile(out, sampleRate, channels, frames, 1200)
        return Decoded(out, sampleRate, channels, frames * 1000L / sampleRate, peaks)
    }

    // ---------- helpers ----------

    private fun peaksFromPcmFile(
        pcm: File,
        sampleRate: Int,
        channels: Int,
        frames: Long,
        maxBuckets: Int
    ): List<Float> {
        if (frames <= 0) return emptyList()
        val framesPerBucket = max(frames / maxBuckets, 1)
        val peaks = ArrayList<Float>()
        val readBuf = ByteArray(4096)
        var bucketMax = 0f
        var framesInBucket = 0
        pcm.inputStream().buffered(1 shl 16).use { stream ->
            while (true) {
                val n = stream.read(readBuf)
                if (n <= 0) break
                var i = 0
                while (i + 1 < n) {
                    val lo = readBuf[i].toInt() and 0xFF
                    val hi = readBuf[i + 1].toInt()
                    val v = ((hi shl 8) or lo).toShort().toInt() / 32768f
                    val a = abs(v)
                    if (a > bucketMax) bucketMax = a
                    i += 2
                    framesInBucket++
                    if (framesInBucket >= framesPerBucket) {
                        peaks.add(bucketMax.coerceIn(0.02f, 1f))
                        bucketMax = 0f
                        framesInBucket = 0
                    }
                }
            }
        }
        if (framesInBucket > 0) peaks.add(bucketMax.coerceIn(0.02f, 1f))
        return peaks
    }

    private fun readIntLE(bytes: ByteArray, off: Int): Int =
        (bytes[off].toInt() and 0xFF) or
            ((bytes[off + 1].toInt() and 0xFF) shl 8) or
            ((bytes[off + 2].toInt() and 0xFF) shl 16) or
            ((bytes[off + 3].toInt() and 0xFF) shl 24)

    private fun readShortLE(bytes: ByteArray, off: Int): Int =
        (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
}
