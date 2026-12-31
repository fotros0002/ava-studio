package com.ava.studio.data.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.StatFs
import androidx.core.content.FileProvider
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.StorageStats
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns all physical file locations and file-level IO:
 * archive (filesDir/recordings), temp encodes (cacheDir/temp),
 * import, export (SAF) and sharing via FileProvider.
 */
@Singleton
class AudioFileManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val recordingsDir: File
        get() = File(context.filesDir, "recordings").apply { mkdirs() }

    val tempDir: File
        get() = File(context.cacheDir, "temp").apply { mkdirs() }

    fun newTempFile(format: AudioFormat): File =
        File(tempDir, "tmp_${System.currentTimeMillis()}.${format.extension}")

    fun storageStats(recordings: List<Recording>): StorageStats {
        val used = recordings.sumOf { it.fileSize }
        val free = runCatching {
            StatFs(context.filesDir.absolutePath).availableBytes
        }.getOrDefault(0L)
        return StorageStats(totalFiles = recordings.size, usedBytes = used, freeBytes = free)
    }

    data class ImportCandidate(val file: File, val format: AudioFormat, val suggestedTitle: String)

    /** Copies an externally picked file (SAF) into the archive. */
    fun importFromUri(uri: Uri): ImportCandidate {
        val resolver = context.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                }
        }.getOrNull()

        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val format = AudioFormat.fromExtension(displayName?.substringAfterLast('.', ""))
            ?: AudioFormat.entries.firstOrNull { it.mimeType == mime }
            ?: AudioFormat.MP3
        val title = displayName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            ?: TimeUtils.autoFileName("AVA", format.extension).substringBeforeLast('.')

        val id = java.util.UUID.randomUUID().toString()
        val target = File(recordingsDir, "$id.importing.${format.extension}")
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Cannot open selected file")
        return ImportCandidate(target, format, title)
    }

    fun finalizeImport(file: File, recordingId: String): File {
        val renamed = File(recordingsDir, "$recordingId.${file.extension}")
        if (!file.renameTo(renamed)) {
            file.copyTo(renamed, overwrite = true)
            file.delete()
        }
        return renamed
    }

    /** Export one recording to a user-picked SAF document. */
    fun exportTo(recording: Recording, targetUri: Uri) {
        context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
            File(recording.filePath).inputStream().use { it.copyTo(out) }
        } ?: throw IllegalStateException("Cannot open export target")
    }

    /** Bulk export into a user-picked SAF tree (folder). */
    fun exportAllToTree(treeUri: Uri, recordings: List<Recording>): Int {
        val tree = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Invalid target folder")
        var count = 0
        recordings.forEach { rec ->
            val safeName = rec.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val target = tree.createFile(rec.mimeType, safeName) ?: return@forEach
            context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                File(rec.filePath).inputStream().use { it.copyTo(out) }
                count++
            }
        }
        return count
    }

    fun shareIntent(recording: Recording): Intent {
        val file = File(recording.filePath)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = recording.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, "${recording.title}.${recording.format.extension}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Removes stale temp encode files (older than [olderThanMs]). */
    fun cleanupTempFiles(olderThanMs: Long = 24 * 60 * 60 * 1000L): Int {
        val cutoff = System.currentTimeMillis() - olderThanMs
        var removed = 0
        tempDir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff && f.delete()) removed++
        }
        // also remove orphaned .importing leftovers
        recordingsDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".importing.mp3") || f.name.endsWith(".importing.wav") ||
                f.name.endsWith(".importing.m4a") || f.name.endsWith(".importing.oga")
            ) {
                if (f.delete()) removed++
            }
        }
        return removed
    }
}
