package com.ava.studio.audio.processing

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.ava.studio.core.common.TimeUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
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

    /**
     * Streams the WAV through: the file is NEVER read into RAM (a large WAV
     * decoded with readBytes() caused real OOM crashes when opening the
     * editor — root cause of the «ویرایش → بسته‌شدن برنامه» report). The
     * per-sample conversion math is identical to the previous in-memory pass.
     */
    private fun decodeWav(path: String, onProgress: (Float) -> Unit): Decoded {
        val input = File(path)
        val totalBytes = input.length()
        var channels = 1
        var sampleRate = 44100
        var bitsPerSample = 16
        var dataLength = 0L
        var scanned = 0L
        var result: Decoded? = null
        BufferedInputStream(FileInputStream(input), 1 shl 16).use { raw ->
            val riff = ByteArray(12)
            readFully(raw, riff)
            require(String(riff, 0, 4, Charsets.US_ASCII) == "RIFF") { "Invalid WAV file" }
            scanned += 12
            val chunkHeader = ByteArray(8)
            var dataOffset = -1L
            while (true) {
                var got = 0
                while (got < 8) {
                    val n = raw.read(chunkHeader, got, 8 - got)
                    if (n < 0) break
                    got += n
                }
                if (got < 8) break
                scanned += 8
                val id = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val size = readIntLE(chunkHeader, 4).toLong() and 0xFFFFFFFFL
                if (id == "fmt " && size >= 16) {
                    val fmt = ByteArray(size.toInt().coerceAtMost(64))
                    readFully(raw, fmt)
                    channels = readShortLE(fmt, 2)
                    sampleRate = readIntLE(fmt, 4)
                    bitsPerSample = readShortLE(fmt, 14)
                    val consumed = fmt.size.toLong()
                    if (size > consumed) skipFully(raw, size - consumed)
                    scanned += size
                } else if (id == "data") {
                    dataOffset = scanned
                    dataLength = if (size > 0) size else (totalBytes - scanned).coerceAtLeast(0)
                    break
                } else {
                    skipFully(raw, size + (size % 2))
                    scanned += size + (size % 2)
                }
            }
            require(dataOffset > 0) { "Invalid WAV file" }

            val out = newTempPcm()
            var frames = 0L
            BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { stream ->
                val bytesPerSample = bitsPerSample / 8
                val frameBytes = channels * bytesPerSample
                require(frameBytes > 0) { "فرمت WAV پشتیبانی نمی‌شود." }
                val blockFrames = 8192
                val blockBuf = ByteArray(blockFrames * frameBytes)
                var remaining = dataLength
                while (remaining >= frameBytes) {
                    val want = minOf(
                        blockBuf.size.toLong(),
                        remaining - (remaining % frameBytes)
                    ).toInt()
                    val read = raw.read(blockBuf, 0, want)
                    if (read <= 0) break
                    val aligned = read - (read % frameBytes)
                    var i = 0
                    while (i + frameBytes <= aligned) {
                        for (c in 0 until channels) {
                            val sample = when (bitsPerSample) {
                                8 -> ((blockBuf[i + c].toInt() - 128) shl 8)
                                16 -> readShortLE(blockBuf, i + c * 2)
                                24 -> blockBuf[i + c * 3].toInt() or
                                    (blockBuf[i + c * 3 + 1].toInt() shl 8) or
                                    (blockBuf[i + c * 3 + 2].toInt() shl 16)
                                32 -> (readIntLE(blockBuf, i + c * 4) shr 16)
                                else -> 0
                            }.toShort()
                            stream.write(sample.toInt() and 0xFF)
                            stream.write((sample.toInt() shr 8) and 0xFF)
                        }
                        i += frameBytes
                        frames++
                    }
                    remaining -= read
                    if (frames % (sampleRate * 5L) == 0L) {
                        val done = (dataLength - remaining).toFloat().coerceAtLeast(1f)
                        onProgress((done / dataLength.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            // write stream fully closed before computing the waveform peaks
            val peaks = peaksFromPcmFile(out, sampleRate, channels, frames, 1200)
            onProgress(1f)
            result = Decoded(out, sampleRate, channels, frames * 1000L / sampleRate, peaks)
        }
        return requireNotNull(result)
    }

    private fun readFully(stream: java.io.InputStream, buffer: ByteArray) {
        var off = 0
        while (off < buffer.size) {
            val n = stream.read(buffer, off, buffer.size - off)
            if (n < 0) break
            off += n
        }
    }

    private fun skipFully(stream: java.io.InputStream, count: Long) {
        var remaining = count
        val skipBuf = ByteArray(8192)
        while (remaining > 0) {
            val skipped = stream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val n = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                if (n < 0) break
                remaining -= n
            }
        }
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
