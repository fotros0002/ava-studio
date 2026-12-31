package com.ava.studio.domain.usecase

import com.ava.studio.domain.model.BookmarkMark
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.StoppedRecording
import com.ava.studio.domain.repository.RecordingRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Moves the finalized temp file produced by the audio engine into the persistent
 * archive and registers its metadata (Room). The original (edited) file is kept
 * untouched when [sourcePath] points to an edited copy.
 */
@Singleton
class SaveRecordingUseCase @Inject constructor(
    private val repository: RecordingRepository
) {
    suspend operator fun invoke(
        stopped: StoppedRecording,
        title: String,
        description: String = "",
        sourceType: com.ava.studio.domain.model.SourceType = com.ava.studio.domain.model.SourceType.RECORDED,
        originalRecordingId: String? = null,
        peaks: List<Float> = stopped.peaks
    ): Recording {
        val tempFile = File(stopped.tempPath)
        val now = System.currentTimeMillis()
        val id = java.util.UUID.randomUUID().toString()
        val archive = File(tempFile.parentFile?.parentFile, "recordings").apply { mkdirs() }
        val target = File(archive, "$id.${stopped.format.extension}")
        if (!tempFile.renameTo(target)) {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
        }

        val bookmarks = stopped.bookmarks.mapIndexed { index, mark ->
            com.ava.studio.domain.model.Bookmark(
                id = java.util.UUID.randomUUID().toString(),
                recordingId = id,
                title = mark.title.ifBlank { "نشانک ${index + 1}" },
                timeMs = mark.timeMs,
                createdAt = now + index
            )
        }
        bookmarks.forEach { repository.addBookmark(it) }

        val recording = com.ava.studio.domain.model.Recording(
            id = id,
            title = title.ifBlank { suggestedTitle(stopped, now) },
            filePath = target.absolutePath,
            durationMs = stopped.durationMs,
            fileSize = target.length(),
            mimeType = stopped.format.mimeType,
            format = stopped.format,
            createdAt = now,
            updatedAt = now,
            bitrate = stopped.bitrateKbps,
            sampleRate = stopped.sampleRateHz,
            description = description,
            sourceType = sourceType,
            originalRecordingId = originalRecordingId,
            peaks = peaks,
            bookmarks = bookmarks
        )
        repository.insert(recording)
        return recording
    }

    private fun suggestedTitle(stopped: StoppedRecording, now: Long): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(now))
        return "AVA_${stopped.format.displayName}_$stamp"
    }
}

/**
 * Deletes recordings (database rows + physical files) after user confirmation.
 * Every transcript linked to the deleted recordings is deleted in the same
 * transaction-like pass, so no orphaned transcript rows can remain (the
 * transcripts table has no FK cascade — the use case is the enforced invariant).
 */
@Singleton
class DeleteRecordingsUseCase @Inject constructor(
    private val repository: RecordingRepository,
    private val transcriptRepository: com.ava.studio.domain.repository.TranscriptRepository
) {
    suspend operator fun invoke(ids: List<String>) {
        ids.forEach { id ->
            repository.getRecording(id)?.let { rec ->
                File(rec.filePath).takeIf { it.exists() }?.delete()
                transcriptRepository.deleteForRecording(id)
            }
        }
        repository.deleteAll(ids)
    }
}
