package com.ava.studio.audio.processing

import android.content.Context
import com.ava.studio.audio.encoding.Mp3Encoder
import com.ava.studio.audio.encoding.StreamingMp3Encoder
import com.ava.studio.domain.model.Recording
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.min

/**
 * Splits long recordings at exact PCM frame boundaries and re-encodes each
 * segment as a standalone MP3. The source recording is never modified.
 *
 * OGG is intentionally not advertised: this app currently bundles LAME/MP3,
 * WAV and AAC/M4A encoders, but no Vorbis/Ogg muxer. MP3 is the supported
 * interoperable output until an Ogg encoder is added.
 */
@Singleton
class AudioSplitManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val decoder: AudioDecoder
) {
    data class Part(
        val file: File,
        val index: Int,
        val durationMs: Long
    )

    suspend fun splitToMp3(recording: Recording, segmentDurationMs: Long): List<Part> =
        withContext(Dispatchers.IO) {
            require(segmentDurationMs in 30_000L..3_600_000L) {
                "Segment duration must be between 30 seconds and 60 minutes"
            }
            check(Mp3Encoder.isAvailable) { "MP3 encoder is unavailable on this device" }

            val decoded = decoder.decode(recording.filePath)
            val outputDir = File(context.filesDir, "audio_splits/${recording.id}")
                .apply { if (!exists() && !mkdirs()) error("Cannot create split output folder") }
            outputDir.listFiles()?.forEach { it.delete() }

            try {
                require(decoded.channels in 1..2) { "Only mono and stereo audio can be split to MP3" }
                val frameBytes = decoded.channels * 2
                val totalFrames = decoded.pcmFile.length() / frameBytes
                val framesPerPart = (decoded.sampleRate.toLong() * segmentDurationMs / 1000L)
                    .coerceAtLeast(1L)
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
                        val index = zeroIndex + 1
                        val partFrames = min(remainingFrames, framesPerPart)
                        val partFile = File(
                            outputDir,
                            String.format(Locale.US, "%s_part%02d.mp3", base, index)
                        )
                        StreamingMp3Encoder(
                            FileOutputStream(partFile),
                            decoded.sampleRate,
                            decoded.channels,
                            128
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
                            durationMs = partFrames * 1000L / decoded.sampleRate
                        )
                        remainingFrames -= partFrames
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
}
