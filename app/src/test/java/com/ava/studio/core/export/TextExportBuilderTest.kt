package com.ava.studio.core.export

import com.ava.studio.domain.model.Transcript
import com.ava.studio.domain.model.TranscriptExportFormat
import com.ava.studio.domain.model.TranscriptSegment
import com.ava.studio.domain.model.TranscriptStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * JVM unit tests for the TXT / Markdown / DOCX export builders,
 * including structural validation of the generated OOXML package.
 */
class TextExportBuilderTest {

    private val sample = Transcript(
        id = "t-1",
        title = "جلسه آموزشی هوش مصنوعی",
        recordingId = "r-1",
        audioPath = "/data/recordings/r-1.mp3",
        audioDurationMs = 195_000L,
        audioSizeBytes = 3_145_728L,
        language = "fa",
        engine = "TinyASR",
        engineVersion = "39021c5",
        rawText = "سلام، این یک نمونه متن فارسی است.",
        editedText = "سلام، این یک نمونهٔ ویرایش‌شده است. (تست)",
        segments = listOf(
            TranscriptSegment("سلام،", 0, 640),
            TranscriptSegment("این", 700, 880)
        ),
        createdAt = 1_767_000_000_000L,
        updatedAt = 1_767_000_500_000L,
        tags = listOf("جلسه", "آموزش"),
        status = TranscriptStatus.READY,
        audioChecksum = "abc123"
    )

    // ---------------------------------------------------------------- TXT --

    @Test
    fun `txt export is utf-8 display text with no injected metadata`() {
        val bytes = TextExportBuilder.toTxt(sample)
        val text = String(bytes, StandardCharsets.UTF_8)
        assertEquals(sample.displayText, text)
        // Persian content survives byte round-trip
        assertTrue(text.contains("ویرایش‌شده"))
    }

    @Test
    fun `txt export falls back to raw text when edited is blank`() {
        val rawOnly = sample.copy(editedText = "")
        val text = String(TextExportBuilder.toTxt(rawOnly), StandardCharsets.UTF_8)
        assertEquals(sample.rawText, text)
    }

    // ------------------------------------------------------------ Markdown --

    @Test
    fun `markdown export includes metadata and escaped structural characters`() {
        val heading = sample.copy(
            rawText = "# سرتیتر ساختگی\nمتن عادی",
            editedText = ""
        )
        val md = String(TextExportBuilder.toMarkdown(heading), StandardCharsets.UTF_8)
        assertTrue(md.startsWith("---\n"))
        assertTrue(md.contains("title: \"جلسه آموزشی هوش مصنوعی\""))
        assertTrue(md.contains("engine: \"TinyASR\""))
        // A leading `#` must be escaped so the spoken text is not turned into a heading
        assertTrue(md.contains("\\# سرتیتر ساختگی"))
        assertFalse(md.contains("\n# سرتیتر"))
        // hard line break preserved
        assertTrue(md.contains("  \n"))
    }

    @Test
    fun `markdown export without metadata has no front matter`() {
        val md = String(TextExportBuilder.toMarkdown(sample, includeMetadata = false), StandardCharsets.UTF_8)
        assertFalse(md.startsWith("---\n"))
        assertTrue(md.contains("ویرایش‌شده"))
    }

    @Test
    fun `markdown escapes list markers and blockquotes`() {
        val tricky = sample.copy(
            rawText = "- آیتم یک\n> نقل قول\n1. شماره‌دار\n```کد\nمتن",
            editedText = ""
        )
        val md = String(TextExportBuilder.toMarkdown(tricky), StandardCharsets.UTF_8)
        // markers themselves are escaped so lines stay literal text in CommonMark
        assertTrue(md.contains("\\- آیتم یک"))
        assertTrue(md.contains("\\> نقل قول"))
        assertTrue(md.contains("1\\. شماره‌دار"))
        assertTrue(md.contains("\\```کد"))
    }

    // ---------------------------------------------------------------- DOCX --

    @Test
    fun `docx package is a valid zip with required parts`() {
        val bytes = TextExportBuilder.toDocx(sample)
        val entries = zipEntries(bytes)
        assertTrue("[Content_Types].xml missing", entries.containsKey("[Content_Types].xml"))
        assertTrue("_rels/.rels missing", entries.containsKey("_rels/.rels"))
        assertTrue("word/document.xml missing", entries.containsKey("word/document.xml"))
        assertTrue("docProps/core.xml missing", entries.containsKey("docProps/core.xml"))
        // zip integrity: reading entries via ZipInputStream above already verifies CRCs
        assertTrue("document.xml must contain body", entries["word/document.xml"]!!.contains("<w:body>"))
    }

    @Test
    fun `docx document xml parses and marks rtl bidi paragraphs`() {
        val docXml = zipEntries(TextExportBuilder.toDocx(sample))["word/document.xml"]!!
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(docXml.toByteArray(StandardCharsets.UTF_8)))
        val paragraphs = doc.getElementsByTagName("w:p")
        assertTrue("expected paragraphs", paragraphs.length >= 4)
        // every paragraph must carry exactly one bidi (RTL) marker
        val bidiCount = Regex("<w:bidi/>").findAll(docXml).count()
        assertEquals("every paragraph must be bidi", paragraphs.length, bidiCount)
        assertTrue("run-level rtl required", docXml.contains("<w:rtl/>"))
        assertTrue("Persian text must be present", docXml.contains("ویرایش‌شده"))
    }

    @Test
    fun `docx escapes xml special characters`() {
        val tricky = sample.copy(
            rawText = "۱ < ۲ و «a & b» \"quo\"",
            editedText = ""
        )
        val docXml = zipEntries(TextExportBuilder.toDocx(tricky))["word/document.xml"]!!
        assertTrue(docXml.contains("&lt;"))
        assertTrue(docXml.contains("&amp;"))
        assertFalse("raw < must not appear in text node", docXml.contains("۱ < ۲"))
        // and the XML must still be parseable
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.newDocumentBuilder()
            .parse(ByteArrayInputStream(docXml.toByteArray(StandardCharsets.UTF_8)))
    }

    @Test
    fun `docx multiline text becomes separate paragraphs`() {
        val multi = sample.copy(
            rawText = "خط اول\nخط دوم\nخط سوم",
            editedText = ""
        )
        val docXml = zipEntries(TextExportBuilder.toDocx(multi))["word/document.xml"]!!
        assertTrue(docXml.contains("خط اول"))
        assertTrue(docXml.contains("خط دوم"))
        assertTrue(docXml.contains("خط سوم"))
        val count = Regex("<w:p>").findAll(docXml).count()
        assertTrue("expected >= 5 paragraphs (meta + 3 lines)", count >= 5)
    }

    // ------------------------------------------------------------ helpers --

    @Test
    fun `file name sanitizer keeps persian and removes illegal characters`() {
        assertEquals("جلسه آموزشی", TextExportBuilder.sanitizeFileName("جلسه آموزشی"))
        assertEquals("bad_name", TextExportBuilder.sanitizeFileName("bad/name"))
        assertEquals("bad_name_2", TextExportBuilder.sanitizeFileName("bad\\name:2"))
        assertEquals("AVA-Transcript", TextExportBuilder.sanitizeFileName("   "))
        assertEquals("no...dots", TextExportBuilder.sanitizeFileName("...no...dots..."))
    }

    @Test
    fun `suggested file name uses correct extension`() {
        assertEquals("جلسه آموزشی هوش مصنوعی.txt",
            TextExportBuilder.suggestedFileName(sample, TranscriptExportFormat.TXT))
        assertEquals("جلسه آموزشی هوش مصنوعی.md",
            TextExportBuilder.suggestedFileName(sample, TranscriptExportFormat.MD))
        assertEquals("جلسه آموزشی هوش مصنوعی.docx",
            TextExportBuilder.suggestedFileName(sample, TranscriptExportFormat.DOCX))
    }

    @Test
    fun `build dispatches by format`() {
        val txt = TextExportBuilder.build(sample, TranscriptExportFormat.TXT)
        assertEquals(sample.displayText, String(txt, StandardCharsets.UTF_8))
        val md = TextExportBuilder.build(sample, TranscriptExportFormat.MD)
        assertTrue(String(md, StandardCharsets.UTF_8).startsWith("---\n"))
        val docx = TextExportBuilder.build(sample, TranscriptExportFormat.DOCX)
        assertTrue(zipEntries(docx).containsKey("word/document.xml"))
    }

    private fun zipEntries(bytes: ByteArray): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val content = zin.readBytes().toString(StandardCharsets.UTF_8)
                map[entry.name] = content
                zin.closeEntry()
            }
        }
        return map
    }
}
