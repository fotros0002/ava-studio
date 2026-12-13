package com.ava.studio.audio.processing

import android.content.Context
import com.ava.studio.audio.encoding.Mp3Encoder
import com.ava.studio.audio.encoding.OggVorbisEncoder
import com.ava.studio.audio.encoding.StreamEncoderFactory
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.min

/**
 * Splits long recordings at exact PCM frame boundaries and re-encodes each
 * segment as a standalone, self-contained file through the shared
 * [StreamingAudioEncoder] contract.
 *
 * Formats: OGG/Vorbis (real vendored libvorbis engine, default) and MP3
 * (LAME). Every part gets its own encoder instance, so each part is fully
 * independent: own headers, own container, playable alone.
 * The source recording is never modified.
 *
 * The split runs on Dispatchers.IO, streams fixed-size PCM chunks (never the
 * whole file in RAM), reports progress, and cleans up partial output on any
 * failure or cancellation.
 */
@Singleton
class AudioSplitManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val decoder: AudioDecoder
) {
    data class Part(
        val file: File,
        val index: Int,
        val durationMs: Long,
        val format: AudioFormat,
        val bitrateKbps: Int,
        val sizeBytes: Long
    )

    suspend fun splitToParts(
        recording: Recording,
        segmentDurationMs: Long,
        format: AudioFormat = AudioFormat.OGG,
        bitrateKbps: Int = DEFAULT_BITRATE_KBPS,
        onProgress: (Float) -> Unit = {}
    ): List<Part> = withContext(Dispatchers.IO) {
        require(segmentDurationMs in 30_000L..3_600_000L) {
            "Segment duration must be between 30 seconds and 60 minutes"
        }
        require(bitrateKbps in 64..320) { "Bitrate out of supported range" }
        when (format) {
            AudioFormat.OGG -> check(OggVorbisEncoder.isAvailable) {
                "OGG/Vorbis encoder is unavailable on this device"
            }
            AudioFormat.MP3 -> check(Mp3Encoder.isAvailable) {
                "MP3 encoder is unavailable on this device"
            }
            else -> check(format != AudioFormat.WAV && format != AudioFormat.M4A) {
                "Split output supports OGG and MP3 in this version"
            }
        }

        val decoded = decoder.decode(recording.filePath)
        val outputDir = File(context.filesDir, "audio_splits/${recording.id}")
            .apply { if (!exists() && !mkdirs()) error("Cannot create split output folder") }
        // Regeneration only happens after an explicit user action; the picker
        // then shows the fresh parts. Cleanup prevents stale/mixed parts.
        outputDir.listFiles()?.forEach { it.delete() }

        try {
            require(decoded.channels in 1..2) { "Only mono and stereo audio can be split" }
            val frameBytes = decoded.channels * 2
            val totalFrames = decoded.pcmFile.length() / frameBytes
            val framesPerPart = SplitMath.framesPerPart(decoded.sampleRate, segmentDurationMs)
            val totalParts = ceil(totalFrames.toDouble() / framesPerPart).toInt()
            require(totalParts in 1..10_000) { "Invalid split count" }

            val base = recording.title
                .substringBeforeLast('.', recording.title)
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .trim()
                .ifBlank { "AVA_Audio" }
            val results = ArrayList<Part>(totalParts)

            DataInputStream(BufferedInputStream(FileInputStream(decoded.pcmFile), 1 shl 16)).use { input ->
                var remainingFrames = totalFrames
                repeat(totalParts) { zeroIndex ->
                    currentCoroutineContext().ensureActive()
                    val index = zeroIndex + 1
                    val partFrames = min(remainingFrames, framesPerPart)
                    val partFile = File(
                        outputDir,
                        String.format(Locale.US, "%s_part%02d.%s", base, index, format.extension)
                    )
                    StreamEncoderFactory.create(
                        partFile, format, decoded.sampleRate, decoded.channels, bitrateKbps
                    ).use { encoder ->
                        var left = partFrames
                        while (left > 0) {
                            val frames = min(left, 8192L).toInt()
                            val bytes = ByteArray(frames * frameBytes)
                            input.readFully(bytes)
                            val samples = ShortArray(frames * decoded.channels)
                            for (i in samples.indices) {
                                val lo = bytes[i * 2].toInt() and 0xFF
                                val hi = bytes[i * 2 + 1].toInt()
                                samples[i] = ((hi shl 8) or lo).toShort()
                            }
                            encoder.encode(samples, frames)
                            left -= frames
                        }
                    }
                    check(partFile.exists() && partFile.length() > 0L) {
                        "Split part $index was not encoded"
                    }
                    results += Part(
                        file = partFile,
                        index = index,
                        durationMs = partFrames * 1000L / decoded.sampleRate,
                        format = format,
                        bitrateKbps = bitrateKbps,
                        sizeBytes = partFile.length()
                    )
                    remainingFrames -= partFrames
                    onProgress(index.toFloat() / totalParts)
                }
            }
            results
        } catch (t: Throwable) {
            outputDir.listFiles()?.forEach { it.delete() }
            throw t
        } finally {
            decoded.pcmFile.delete()
        }
    }

    companion object {
        const val DEFAULT_BITRATE_KBPS = 128
    }
}
