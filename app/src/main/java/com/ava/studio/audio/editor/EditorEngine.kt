package com.ava.studio.audio.editor

import android.content.Context
import com.ava.studio.audio.encoding.StreamEncoderFactory
import com.ava.studio.audio.encoding.StreamingMp3Encoder
import com.ava.studio.audio.encoding.WavStreamWriter
import com.ava.studio.audio.processing.AudioDecoder
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.domain.model.AudioFormat as OutputFormat
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.StoppedRecording
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Real PCM editing engine: selections, trim, cut, split, undo/redo and
 * true re-encode export (MP3/WAV/M4A). The original file is never modified.
 */
@Singleton
class EditorEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val decoder: AudioDecoder,
    private val fileManager: AudioFileManager
) {

    data class Segment(val startSample: Long, val endSample: Long)

    data class EditorData(
        val pcmFile: File,
        val sampleRate: Int,
        val channels: Int,
        val sourceDurationMs: Long,
        val peaks: List<Float>,
        val segments: List<Segment>,
        val original: Recording,
        val bookmarks: List<Bookmark>
    )

    private var data: EditorData? = null
    private val undoStack = ArrayDeque<List<Segment>>()
    private val redoStack = ArrayDeque<List<Segment>>()

    val current: EditorData? get() = data
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    suspend fun open(
        recording: Recording,
        bookmarks: List<Bookmark>,
        onProgress: (Float) -> Unit = {}
    ): EditorData = withContext(Dispatchers.IO) {
        close()
        val decoded = decoder.decode(recording.filePath, onProgress)
        val totalFrames = decoded.durationMs * decoded.sampleRate / 1000L
        undoStack.clear()
        redoStack.clear()
        EditorData(
            pcmFile = decoded.pcmFile,
            sampleRate = decoded.sampleRate,
            channels = decoded.channels,
            sourceDurationMs = decoded.durationMs,
            peaks = decoded.peaks,
            segments = listOf(Segment(0, totalFrames)),
            original = recording,
            bookmarks = bookmarks
        ).also { data = it }
    }

    private fun commit(segments: List<Segment>): EditorData? {
        val d = data ?: return null
        val valid = segments.filter { it.endSample > it.startSample }
        if (valid == d.segments) return null
        return d.copy(segments = valid).also {
            data = it
            undoStack.addLast(d.segments)
            redoStack.clear()
        }
    }

    fun trimStart(startMs: Long): EditorData? {
        val d = data ?: return null
        if (d.segments.isEmpty()) return null
        val start = sampleOf(startMs, d.sampleRate)
        // Clip every kept segment independently; cut regions must never come back.
        return commit(clipSegmentsStart(d.segments, start))
    }

    fun trimEnd(endMs: Long): EditorData? {
        val d = data ?: return null
        if (d.segments.isEmpty()) return null
        val end = sampleOf(endMs, d.sampleRate)
        return commit(clipSegmentsEnd(d.segments, end))
    }

    fun cutSelection(startMs: Long, endMs: Long): EditorData? {
        val d = data ?: return null
        if (d.segments.isEmpty()) return null
        val s = sampleOf(startMs, d.sampleRate)
        val e = sampleOf(endMs, d.sampleRate)
        if (e <= s) return null
        return commit(cutSegments(d.segments, s, e))
    }

    fun splitAt(playheadMs: Long): EditorData? {
        val d = data ?: return null
        if (d.segments.isEmpty()) return null
        val p = sampleOf(playheadMs, d.sampleRate)
        val (split, out) = splitSegments(d.segments, p)
        return if (split) commit(out) else null
    }

    fun undo(): EditorData? {
        val d = data ?: return null
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(d.segments)
        return d.copy(segments = previous).also { data = it }
    }

    fun redo(): EditorData? {
        val d = data ?: return null
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(d.segments)
        return d.copy(segments = next).also { data = it }
    }

    fun totalDurationMs(): Long {
        val d = data ?: return 0
        return d.segments.sumOf { it.endSample - it.startSample } * 1000L / d.sampleRate
    }

    /** Pure segment operations (unit-tested): used by the edit commands above. */
    companion object {

        /** Keeps everything from [startSample] onward, clipping each kept segment. */
        fun clipSegmentsStart(
            segments: List<Segment>,
            startSample: Long
        ): List<Segment> = segments.mapNotNull { seg ->
            val s = max(seg.startSample, startSample)
            if (seg.endSample > s) Segment(s, seg.endSample) else null
        }

        /** Keeps everything before [endSample], clipping each kept segment. */
        fun clipSegmentsEnd(
            segments: List<Segment>,
            endSample: Long
        ): List<Segment> = segments.mapNotNull { seg ->
            val e = min(seg.endSample, endSample)
            if (e > seg.startSample) Segment(seg.startSample, e) else null
        }

        /** Removes the [startSample, endSample) range from every kept segment. */
        fun cutSegments(
            segments: List<Segment>,
            startSample: Long,
            endSample: Long
        ): List<Segment> {
            val out = mutableListOf<Segment>()
            segments.forEach { seg ->
                if (seg.endSample <= startSample || seg.startSample >= endSample) {
                    out.add(seg)
                } else {
                    if (seg.startSample < startSample) out.add(Segment(seg.startSample, startSample))
                    if (seg.endSample > endSample) out.add(Segment(endSample, seg.endSample))
                }
            }
            return out
        }

        /** Splits the segment containing [sample] into two at that point. */
        fun splitSegments(
            segments: List<Segment>,
            sample: Long
        ): Pair<Boolean, List<Segment>> {
            val out = mutableListOf<Segment>()
            var split = false
            segments.forEach { seg ->
                if (!split && sample > seg.startSample + 1 && sample < seg.endSample - 1) {
                    out.add(Segment(seg.startSample, sample))
                    out.add(Segment(sample, seg.endSample))
                    split = true
                } else out.add(seg)
            }
            return split to out
        }
    }

    /** True export: reads PCM ranges and streams them into a fresh encoded file. */
    suspend fun export(
        format: OutputFormat,
        bitrateKbps: Int,
        title: String
    ): StoppedRecording? = withContext(Dispatchers.IO) {
        val d = data ?: return@withContext null
        // Nothing selected to export: refuse instead of producing an empty file.
        val keptFrames = d.segments.sumOf { it.endSample - it.startSample }
        if (keptFrames <= 0) return@withContext null
        val outFile = fileManager.newTempFile(format)
        val encoder = StreamEncoderFactory.create(outFile, format, d.sampleRate, d.channels, bitrateKbps)
        val blockFrames = 8192
        val blockBytes = blockFrames * d.channels * 2
        val buffer = ByteArray(blockBytes)
        val shorts = ShortArray(blockFrames * d.channels)
        try {
            RandomAccessFile(d.pcmFile, "r").use { raf ->
                d.segments.forEach { seg ->
                    val startByte = seg.startSample * d.channels * 2
                    val lengthFrames = (seg.endSample - seg.startSample)
                    var remaining = lengthFrames
                    var fileOffset = startByte
                    while (remaining > 0) {
                        val take = min(remaining, blockFrames.toLong()).toInt()
                        val need = take * d.channels * 2
                        raf.seek(fileOffset)
                        val read = raf.read(buffer, 0, need)
                        if (read <= 0) break
                        val framesRead = read / (d.channels * 2)
                        var j = 0
                        val n = framesRead * d.channels
                        while (j < n) {
                            shorts[j] = (((buffer[2 * j].toInt() and 0xFF) or
                                ((buffer[2 * j + 1].toInt() and 0xFF) shl 8)).toShort())
                            j++
                        }
                        when (encoder) {
                            is StreamingMp3Encoder -> encoder.encode(shorts, framesRead)
                            is WavStreamWriter -> encoder.encode(shorts, n)
                            else -> (encoder as? com.ava.studio.audio.encoding.AacStreamEncoder)
                                ?.encode(shorts, framesRead)
                        }
                        fileOffset += framesRead * d.channels * 2
                        remaining -= framesRead
                    }
                }
            }
        } finally {
            when (encoder) {
                is StreamingMp3Encoder -> encoder.close()
                is WavStreamWriter -> encoder.close()
                else -> (encoder as? com.ava.studio.audio.encoding.AacStreamEncoder)?.close()
            }
        }
        if (!outFile.exists() || outFile.length() == 0L) return@withContext null
        StoppedRecording(
            tempPath = outFile.absolutePath,
            suggestedTitle = title.ifBlank { "${d.original.title} (ویرایش‌شده)" },
            durationMs = totalDurationMs(),
            fileSize = outFile.length(),
            format = format,
            bitrateKbps = bitrateKbps,
            sampleRateHz = d.sampleRate,
            peaks = resampledPeaks(d),
            bookmarks = d.bookmarks.map { com.ava.studio.domain.model.BookmarkMark(it.timeMs, it.title, it.colorArgb) }
        )
    }

    private fun resampledPeaks(d: EditorData): List<Float> {
        if (d.peaks.isEmpty()) return emptyList()
        val totalFrames = d.sourceDurationMs * d.sampleRate / 1000L
        if (totalFrames <= 0) return emptyList()
        val kept = d.segments.sumOf { it.endSample - it.startSample }
        val ratio = kept.toFloat() / totalFrames
        val target = (d.peaks.size * ratio).toInt().coerceIn(1, 600)
        val sourcePerSegment = d.peaks.map { p -> p } // scaled proportionally
        val out = ArrayList<Float>(target)
        val bucket = d.peaks.size.toFloat() / target
        for (i in 0 until target) {
            val from = (i * bucket).toInt()
            val to = max(from + 1, ((i + 1) * bucket).toInt())
            var m = 0f
            for (j in from until min(to, d.peaks.size)) m = max(m, sourcePerSegment[j])
            out.add(m)
        }
        return out
    }

    private fun sampleOf(ms: Long, sampleRate: Int): Long =
        (ms * sampleRate / 1000L).coerceAtLeast(0)

    fun close() {
        data?.pcmFile?.delete()
        data = null
        undoStack.clear()
        redoStack.clear()
    }
}
