package com.ava.studio.data.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.ava.studio.core.export.TextExportBuilder
import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptExportFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes transcript exports to SAF targets and builds Android share intents:
 * text share, single-file share, and an audio+text ZIP bundle.
 * No transcript content is logged here (privacy rule of Issue #7 F).
 */
@Singleton
class TranscriptExporter @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /** Writes [transcript] into a user-picked SAF document (CreateDocument). */
    fun exportTo(
        uri: Uri,
        transcript: Transcript,
        format: TranscriptExportFormat,
        includeMetadata: Boolean = true
    ) {
        val bytes = TextExportBuilder.build(transcript, format, includeMetadata)
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("Cannot open export target")
        validateWritten(uri, bytes.size.toLong(), format)
    }

    /** Re-opens the written file and verifies length + decodability (Issue #7 F). */
    private fun validateWritten(uri: Uri, expectedSize: Long, format: TranscriptExportFormat) {
        val written = context.contentResolver.openInputStream(uri)?.use { input ->
            input.readBytes().size.toLong()
        } ?: throw IllegalStateException("خروجی ذخیره‌شده قابل بازخوانی نیست.")
        check(written == expectedSize) {
            "حجم فایل خروجی با متن اصلی مطابقت ندارد ($written != $expectedSize)."
        }
        if (format == TranscriptExportFormat.DOCX) {
            // DOCX must still be a readable zip after write
            context.contentResolver.openInputStream(uri)?.use { input ->
                java.util.zip.ZipInputStream(input.buffered()).use { zin ->
                    val first = zin.nextEntry ?: throw IllegalStateException("فایل DOCX معتبر نیست.")
                    check(first.name.isNotBlank()) { "ساختار DOCX خراب است." }
                }
            }
        }
    }

    /** Share plain text (clipboard-style share without a file). */
    fun shareTextIntent(transcript: Transcript): Intent =
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, transcript.displayText)
                putExtra(Intent.EXTRA_TITLE, transcript.title)
            },
            "اشتراک‌گذاری متن"
        )

    /** Writes the export to a private cache file and returns a share intent for it. */
    fun shareFileIntent(transcript: Transcript, format: TranscriptExportFormat): Intent {
        val bytes = TextExportBuilder.build(transcript, format)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, TextExportBuilder.suggestedFileName(transcript, format))
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "اشتراک‌گذاری فایل"
        )
    }

    /**
     * Builds an audio+text bundle (ZIP: audio file + transcript in all three
     * formats + metadata.json) and returns a share intent for it.
     * The bundle layout is documented in docs/export-bundle.md.
     */
    fun shareBundleIntent(
        transcript: Transcript,
        audioFile: File?,
        progress: ((String) -> Unit)? = null
    ): Intent {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val base = TextExportBuilder.sanitizeFileName(transcript.title)
        val zipFile = File(dir, "$base.zip")
        java.util.zip.ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
            audioFile?.let { audio ->
                zip.putNextEntry(java.util.zip.ZipEntry("audio/${audio.name}"))
                audio.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            TranscriptExportFormat.entries.forEach { format ->
                zip.putNextEntry(java.util.zip.ZipEntry("transcript.${format.extension}"))
                zip.write(TextExportBuilder.build(transcript, format))
                zip.closeEntry()
            }
            progress?.invoke("metadata")
            val meta = buildString {
                append("{\n")
                append("  \"title\": ${jsonString(transcript.title)},\n")
                append("  \"language\": ${jsonString(transcript.language)},\n")
                append("  \"engine\": ${jsonString(transcript.engine)},\n")
                append("  \"engineVersion\": ${jsonString(transcript.engineVersion)},\n")
                append("  \"createdAt\": ${transcript.createdAt},\n")
                append("  \"durationMs\": ${transcript.audioDurationMs},\n")
                append("  \"audioChecksum\": ${transcript.audioChecksum?.let { jsonString(it) } ?: "null"},\n")
                append("  \"hasTimestamps\": ${transcript.hasTimestamps}\n")
                append("}\n")
            }
            zip.putNextEntry(java.util.zip.ZipEntry("metadata.json"))
            zip.write(meta.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zipFile)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, zipFile.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "اشتراک‌گذاری صوت و متن"
        )
    }

    private fun jsonString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r") + "\""
}
