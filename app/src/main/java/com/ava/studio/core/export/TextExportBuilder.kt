package com.ava.studio.core.export

import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptExportFormat
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds TXT / Markdown / DOCX exports from a transcript.
 *
 * Pure JVM code (no Android imports) so it is unit-testable:
 * the DOCX is a minimal but spec-valid OOXML package written with
 * java.util.zip; it opens in Word and LibreOffice without extra
 * dependencies (keeps the GPL-3.0 dependency footprint unchanged).
 *
 * The exported text is the user's display text ([Transcript.displayText] =
 * edited copy when present, otherwise the immutable engine output).
 */
object TextExportBuilder {

    const val DOCX_NAMESPACE: String =
        "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    // ---------------------------------------------------------------- TXT --

    /**
     * Plain UTF-8 text: the transcript content only, in the original RTL
     * order, no metadata injected into the body.
     */
    fun toTxt(transcript: Transcript): ByteArray =
        transcript.displayText.toByteArray(StandardCharsets.UTF_8)

    // ------------------------------------------------------------ Markdown --

    /**
     * Valid Markdown: optional metadata block, then the transcript
     * with CommonMark structural escaping. Only lines that would be parsed as
     * structure (leading `#`, list markers, blockquote, fenced code markers)
     * are escaped so the spoken text keeps its literal meaning.
     */
    fun toMarkdown(transcript: Transcript, includeMetadata: Boolean = true): ByteArray {
        val sb = StringBuilder()
        if (includeMetadata) {
            sb.append("---\n")
            sb.append("title: ").append(escapeYamlScalar(transcript.title)).append('\n')
            sb.append("created: ").append(isoDate(transcript.createdAt)).append('\n')
            sb.append("duration_ms: ").append(transcript.audioDurationMs).append('\n')
            sb.append("language: ").append(transcript.language).append('\n')
            sb.append("engine: ").append(escapeYamlScalar(transcript.engine)).append('\n')
            sb.append("engine_version: ").append(escapeYamlScalar(transcript.engineVersion)).append('\n')
            sb.append("---\n\n")
        }
        val body = transcript.displayText
        body.split('\n').forEachIndexed { index, line ->
            if (index > 0) sb.append("  \n") // hard line break keeps visual line structure
            sb.append(escapeMarkdownStructural(line))
        }
        sb.append('\n')
        return sb.toString().toByteArray(StandardCharsets.UTF_8)
    }

    private fun escapeMarkdownStructural(line: String): String {
        val trimmed = line.trimStart()
        val leading = line.take(line.length - trimmed.length)
        val escaped = when {
            trimmed.startsWith("#") -> trimmed.replaceFirst("#", "\\#")
            trimmed.startsWith(">") -> trimmed.replaceFirst(">", "\\>")
            else -> {
                // Escape the structural MARKER itself so the line stays literal
                // text in CommonMark; explicit find+slice avoids the
                // regex-replacement string escaping traps entirely.
                val bullet = Regex("^([-*+]) ").find(trimmed)
                val ordered = Regex("^(\\d{1,9})([.)]) ").find(trimmed)
                when {
                    bullet != null ->
                        "\\" + bullet.groupValues[1] + " " +
                            trimmed.substring(bullet.value.length)
                    ordered != null ->
                        ordered.groupValues[1] + "\\" + ordered.groupValues[2] + " " +
                            trimmed.substring(ordered.value.length)
                    trimmed.startsWith("```") -> "\\" + trimmed
                    else -> trimmed
                }
            }
        }
        return leading + escaped
    }

    private fun escapeYamlScalar(value: String): String =
        "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

    // ---------------------------------------------------------------- DOCX --

    /**
     * Minimal valid DOCX (OOXML / ECMA-376): paragraphs with RTL (bidi)
     * document direction so Persian text renders correctly in Word and
     * LibreOffice. No external dependencies.
     */
    fun toDocx(transcript: Transcript, includeMetadata: Boolean = true): ByteArray {
        val paragraphs = buildList {
            if (includeMetadata) {
                add(metaParagraph("عنوان: ${transcript.title}"))
                add(metaParagraph("تاریخ ایجاد: ${isoDate(transcript.createdAt)}"))
                add(metaParagraph("زبان: ${transcript.language} • موتور: ${transcript.engine} ${transcript.engineVersion}"))
                add(metaParagraph("مدت صوت: ${transcript.audioDurationMs / 1000} ثانیه"))
            }
            transcript.displayText.split('\n').forEach { line ->
                add(bodyParagraph(line.ifBlank { "\u00A0" }))
            }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="$DOCX_NAMESPACE"><w:body>${paragraphs.joinToString("")}</w:body></w:document>"""

        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip.buffered()).use { out ->
            putEntry(out, "[Content_Types].xml", CONTENT_TYPES_XML)
            putEntry(out, "_rels/.rels", ROOT_RELS_XML)
            putEntry(out, "word/document.xml", documentXml)
            putEntry(out, "docProps/core.xml", corePropsXml(transcript))
        }
        return zip.toByteArray()
    }

    private fun putEntry(out: ZipOutputStream, name: String, content: String) {
        out.putNextEntry(ZipEntry(name))
        out.write(content.toByteArray(StandardCharsets.UTF_8))
        out.closeEntry()
    }

    private fun metaParagraph(text: String): String =
        paragraph(text, italic = true, sizeHalfPoints = "18")

    private fun bodyParagraph(text: String): String =
        paragraph(text, italic = false, sizeHalfPoints = "24")

    private fun paragraph(text: String, italic: Boolean, sizeHalfPoints: String): String {
        val runProps = buildString {
            append("<w:rPr>")
            if (italic) append("<w:i/>")
            append("<w:rtl/>")
            append("<w:sz w:val=\"").append(sizeHalfPoints).append("\"/>")
            append("<w:szCs w:val=\"").append(sizeHalfPoints).append("\"/>")
            append("</w:rPr>")
        }
        return "<w:p><w:pPr><w:bidi/><w:jc w:val=\"right\"/></w:pPr>" +
            "<w:r>$runProps<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun corePropsXml(transcript: Transcript): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>${xmlEscape(transcript.title)}</dc:title><dc:creator>AVA Studio</dc:creator><cp:keywords>${xmlEscape(transcript.tags.joinToString(", "))}</cp:keywords></cp:coreProperties>"""

    private const val CONTENT_TYPES_XML: String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/></Types>"""

    private const val ROOT_RELS_XML: String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/></Relationships>"""

    // ------------------------------------------------------------- helpers --

    fun xmlEscape(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun isoDate(epochMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(epochMs))

    /**
     * File-name sanitizer for exported files: keeps Persian letters and
     * digits, replaces path/illegal characters with `_`, trims separators.
     */
    fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.', ' ')
        return if (cleaned.isBlank()) "AVA-Transcript" else cleaned.take(120)
    }

    fun build(
        transcript: Transcript,
        format: TranscriptExportFormat,
        includeMetadata: Boolean = true
    ): ByteArray = when (format) {
        TranscriptExportFormat.TXT -> toTxt(transcript)
        TranscriptExportFormat.MD -> toMarkdown(transcript, includeMetadata)
        TranscriptExportFormat.DOCX -> toDocx(transcript, includeMetadata)
    }

    fun suggestedFileName(transcript: Transcript, format: TranscriptExportFormat): String =
        "${sanitizeFileName(transcript.title)}.${format.extension}"
}
