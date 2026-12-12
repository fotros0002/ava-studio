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
import java.io.RandomAccessFile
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

    private fun newTempPcm(): File =
        File(context.cacheDir, "pcm_${System.currentTimeMillis()}.tmp")

    // ---------- WAV ----------

    /**
     * Pure WAV header parser (unit-testable): walks RIFF chunks with explicit
     * positions and returns the fmt fields plus the exact data-chunk location.
     * Implemented in the companion object as [parseWavHeader].
     */
    data class WavHeader(
        val channels: Int,
        val sampleRateHz: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataLength: Long
    )

    /**
     * QA fix: the previous implementation read the entire file into RAM
     * (input.readBytes) and an hour-long WAV (hundreds of MB) would OOM.
     * Chunks are now streamed from disk; 24-bit samples are sign-extended correctly.
     */
    private fun decodeWav(path: String, onProgress: (Float) -> Unit): Decoded {
        val input = File(path)
        val header = parseWavHeader(input)
        val channels = header.channels
        val sampleRate = header.sampleRateHz
        val bitsPerSample = header.bitsPerSample
        val dataOffset = header.dataOffset
        val dataLength = header.dataLength

        val bytesPerSample = bitsPerSample / 8
        val frameBytes = channels * bytesPerSample
        require(frameBytes > 0) { "Invalid WAV format" }

        val out = newTempPcm()
        val stream = BufferedOutputStream(FileOutputStream(out), 1 shl 16)
        var frames = 0L
        val end = min(dataOffset + dataLength, input.length())
        val totalData = (end - dataOffset).coerceAtLeast(1)
        val blockFrames = 8192
        val buf = ByteArray(blockFrames * frameBytes)
        RandomAccessFile(input, "r").use { raf ->
            raf.seek(dataOffset)
            var position = dataOffset
            while (position + frameBytes <= end) {
                val want = min(blockFrames * frameBytes.toLong(), (end - position)).toInt()
                val read = raf.read(buf, 0, want)
                if (read <= 0) break
                val usable = read - (read % frameBytes) // keep frame alignment
                var i = 0
                while (i + frameBytes <= usable) {
                    for (c in 0 until channels) {
                        val sample = when (bitsPerSample) {
                            8 -> ((buf[i + c].toInt() - 128) shl 8)
                            16 -> readShortLE(buf, i + c * 2)
                            24 -> {
                                var v = buf[i + c * 3].toInt() and 0xFF or
                                    ((buf[i + c * 3 + 1].toInt() and 0xFF) shl 8) or
                                    ((buf[i + c * 3 + 2].toInt() and 0xFF) shl 16)
                                if (v and 0x800000 != 0) v = v or (0xFF000000.toInt()) // sign-extend
                                v shr 8
                            }
                            32 -> (readIntLE(buf, i + c * 4) shr 16)
                            else -> 0
                            }.toShort()
                        stream.write(sample.toInt() and 0xFF)
                        stream.write((sample.toInt() shr 8) and 0xFF)
                    }
                    frames++
                    i += frameBytes
                }
                position += usable
                if (frames % (sampleRate * 5L) == 0L && sampleRate > 0) {
                    onProgress(((position - dataOffset).toFloat() / totalData))
                }
            }
        }
        stream.close()
        onProgress(1f)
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

    private fun readUIntLE(bytes: ByteArray, off: Int): Long =
        readIntLE(bytes, off).toLong() and 0xFFFFFFFFL

    private fun readShortLE(bytes: ByteArray, off: Int): Int =
        (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)

    companion object {
        private fun readIntLE(bytes: ByteArray, off: Int): Int =
            (bytes[off].toInt() and 0xFF) or
                ((bytes[off + 1].toInt() and 0xFF) shl 8) or
                ((bytes[off + 2].toInt() and 0xFF) shl 16) or
                ((bytes[off + 3].toInt() and 0xFF) shl 24)

        private fun readUIntLE(bytes: ByteArray, off: Int): Long =
            readIntLE(bytes, off).toLong() and 0xFFFFFFFFL

        private fun readShortLE(bytes: ByteArray, off: Int): Int =
            (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        /**
         * Pure WAV header parser (unit-testable): walks RIFF chunks with explicit
         * positions and returns the fmt fields plus the exact data-chunk location.
         */
        fun parseWavHeader(input: File): WavHeader {
            var channels = 1
            var sampleRate = 44100
            var bitsPerSample = 16
            var dataOffset = -1L
            var dataLength = 0L
            RandomAccessFile(input, "r").use { raf ->
                val header = ByteArray(12)
                raf.readFully(header)
                require(
                    String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                        String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
                ) { "Invalid WAV file" }
                val chunkHead = ByteArray(8)
                val fileLen = input.length()
                var chunkStart = 12L // right after "RIFF" + size + "WAVE"
                while (chunkStart + 8 <= fileLen) {
                    raf.seek(chunkStart)
                    raf.readFully(chunkHead)
                    val chunkId = String(chunkHead, 0, 4, Charsets.US_ASCII)
                    val chunkSize = readUIntLE(chunkHead, 4)
                    val dataStart = chunkStart + 8
                    if (chunkId == "data") {
                        dataOffset = dataStart
                        dataLength = if (chunkSize > 0) chunkSize else (fileLen - dataOffset)
                        // fmt always precedes data in well-formed WAVs; stop scanning
                        // so random payload bytes can never be misread as chunk headers.
                        break
                    }
                    if (chunkId == "fmt " && chunkSize >= 16) {
                        raf.seek(dataStart)
                        val fmt = ByteArray(16)
                        raf.readFully(fmt)
                        channels = readShortLE(fmt, 2)
                        sampleRate = readIntLE(fmt, 4)
                        bitsPerSample = readShortLE(fmt, 14)
                    }
                    chunkStart = dataStart + chunkSize + (chunkSize % 2)
                }
            }
            require(dataOffset > 0) { "Invalid WAV file: no data chunk" }
            return WavHeader(channels, sampleRate, bitsPerSample, dataOffset, dataLength)
        }
    }
}
