package com.ava.studio.data.repository

import com.ava.studio.domain.model.TranscriptSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for the transcript segments JSON persistence format. */
class SegmentsJsonTest {

    @Test
    fun `segments round-trip preserves text and timestamps`() {
        val segments = listOf(
            TranscriptSegment("سلام،", 0, 640),
            TranscriptSegment("این", 700, 880),
            TranscriptSegment("یک آزمایش", 940, 1_820)
        )
        val json = segmentsToJson(segments)
        val parsed = parseSegments(json)
        assertEquals(segments, parsed)
    }

    @Test
    fun `empty and blank json parse to empty list`() {
        assertTrue(parseSegments("").isEmpty())
        assertTrue(parseSegments("   ").isEmpty())
    }

    @Test
    fun `corrupt json does not throw and yields empty list`() {
        assertTrue(parseSegments("{not json]").isEmpty())
        assertTrue(parseSegments("null").isEmpty())
    }

    @Test
    fun `malformed entries are skipped but valid ones survive`() {
        // entry 1 lacks text (optJSONObject still succeeds, text blank -> kept with blank text?
        // parseSegments keeps items with text; blank-text items are dropped)
        val json = """[{"startMs":0,"endMs":10},{"text":"سلام","startMs":100,"endMs":200}]"""
        val parsed = parseSegments(json)
        assertEquals(1, parsed.size)
        assertEquals("سلام", parsed[0].text)
        assertEquals(100L, parsed[0].startMs)
        assertEquals(200L, parsed[0].endMs)
    }

    @Test
    fun `tags round-trip`() {
        val tags = listOf("جلسه", "آموزش", "کار")
        assertEquals(tags, parseTags(tagsToJson(tags)))
        assertTrue(parseTags("").isEmpty())
        assertTrue(parseTags("[broken").isEmpty())
    }
}
