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
import javax.inject.Named
import javax.inject.Singleton

/**
 * Moves the finalized temp file produced by the audio engine into the persistent
 * archive and registers its metadata (Room). The original (edited) file is kept
 * untouched when [sourcePath] points to an edited copy.
 *
 * Contract details (QA-fixed):
 * - The archive directory is injected explicitly; user recordings always live in
 *   internal app storage (filesDir/recordings), never in cache (which the OS may wipe).
 * - The recording row is inserted BEFORE its bookmarks, satisfying the Room
 *   foreign key (bookmarks.recordingId -> recordings.id).
 */
@Singleton
class SaveRecordingUseCase @Inject constructor(
    private val repository: RecordingRepository,
    @Named("recordingsArchiveDir") private val archiveDir: File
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
        val archive = archiveDir.apply { mkdirs() }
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
        // The parent row must exist before bookmarks (foreign key constraint).
        repository.insert(recording)
        bookmarks.forEach { repository.addBookmark(it) }
        return recording
    }

    private fun suggestedTitle(stopped: StoppedRecording, now: Long): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(now))
        return "AVA_${stopped.format.displayName}_$stamp"
    }
}

/** Deletes recordings (database rows + physical files) after user confirmation. */
@Singleton
class DeleteRecordingsUseCase @Inject constructor(
    private val repository: RecordingRepository
) {
    suspend operator fun invoke(ids: List<String>) {
        if (ids.isEmpty()) return
        // Remove DB rows first (bookmarks cascade), then best-effort delete files.
        val paths = ids.mapNotNull { repository.getRecording(it)?.filePath }
        repository.deleteAll(ids)
        paths.forEach { path ->
            File(path).takeIf { it.exists() }?.delete()
        }
    }
}
