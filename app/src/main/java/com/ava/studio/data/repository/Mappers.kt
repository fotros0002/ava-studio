package com.ava.studio.data.repository

import androidx.room.Embedded
import androidx.room.Relation
import com.ava.studio.data.db.BookmarkEntity
import com.ava.studio.data.db.RecordingEntity
import com.ava.studio.data.db.RecordingWithBookmarks
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.SourceType
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Mappers {

    fun RecordingWithBookmarks.toDomain(): Recording = Recording(
        id = recording.id,
        title = recording.title,
        filePath = recording.filePath,
        durationMs = recording.durationMs,
        fileSize = recording.fileSize,
        mimeType = recording.mimeType,
        format = AudioFormat.fromExtension(recording.format) ?: AudioFormat.MP3,
        createdAt = recording.createdAt,
        updatedAt = recording.updatedAt,
        bitrate = recording.bitrate,
        sampleRate = recording.sampleRate,
        description = recording.description,
        isFavorite = recording.isFavorite,
        sourceType = runCatching { SourceType.valueOf(recording.sourceType) }
            .getOrDefault(SourceType.RECORDED),
        originalRecordingId = recording.originalRecordingId,
        peaks = peaksFromBytes(recording.peaks),
        bookmarks = bookmarks.map { it.toDomain() }
    )

    fun BookmarkEntity.toDomain(): Bookmark = Bookmark(
        id = id, recordingId = recordingId, title = title, timeMs = timeMs,
        description = description, colorArgb = colorArgb, createdAt = createdAt
    )

    fun Bookmark.toEntity(): BookmarkEntity = BookmarkEntity(
        id = id, recordingId = recordingId, title = title, timeMs = timeMs,
        description = description, colorArgb = colorArgb, createdAt = createdAt
    )

    fun Recording.toEntity(): RecordingEntity = RecordingEntity(
        id = id, title = title, filePath = filePath, durationMs = durationMs,
        fileSize = fileSize, mimeType = mimeType, format = format.extension,
        createdAt = createdAt, updatedAt = updatedAt, bitrate = bitrate,
        sampleRate = sampleRate, description = description, isFavorite = isFavorite,
        sourceType = sourceType.name, originalRecordingId = originalRecordingId,
        peaks = peaksToBytes(peaks)
    )

    fun peaksToBytes(peaks: List<Float>): ByteArray {
        val buffer = ByteBuffer.allocate(peaks.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        peaks.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun peaksFromBytes(bytes: ByteArray?): List<Float> {
        if (bytes == null || bytes.isEmpty()) return emptyList()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ArrayList<Float>(bytes.size / 4)
        while (buffer.remaining() >= 4) out.add(buffer.float)
        return out
    }
}
