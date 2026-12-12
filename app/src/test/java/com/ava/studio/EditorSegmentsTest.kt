package com.ava.studio

import com.ava.studio.audio.editor.EditorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure segment-math regression tests for the editor.
 * Guards the QA fix where trimStart/trimEnd used to crash on an empty segment
 * list and resurrect previously cut audio when merged into a single segment.
 */
class EditorSegmentsTest {

    private fun seg(s: Long, e: Long) = EditorEngine.Segment(s, e)

    @Test
    fun `trimStart clips only audio before the cut point`() {
        val out = EditorEngine.clipSegmentsStart(listOf(seg(0, 1000)), 300)
        assertEquals(listOf(seg(300, 1000)), out)
    }

    @Test
    fun `trimStart past everything yields empty list without crash`() {
        val out = EditorEngine.clipSegmentsStart(listOf(seg(0, 100)), 500)
        assertTrue(out.isEmpty())
    }

    @Test
    fun `trimEnd clips only audio after the cut point`() {
        val out = EditorEngine.clipSegmentsEnd(listOf(seg(0, 1000)), 700)
        assertEquals(listOf(seg(0, 700)), out)
    }

    @Test
    fun `trimEnd before everything yields empty list without crash`() {
        val out = EditorEngine.clipSegmentsEnd(listOf(seg(500, 1000)), 100)
        assertTrue(out.isEmpty())
    }

    @Test
    fun `trim after cut never resurrects cut regions`() {
        // 0..1000 with 300..500 cut out -> kept: [0..300, 500..1000]
        val cut = EditorEngine.cutSegments(listOf(seg(0, 1000)), 300, 500)
        assertEquals(listOf(seg(0, 300), seg(500, 1000)), cut)
        // trimStart(200) must keep both pieces clipped, not merge them.
        val trimmed = EditorEngine.clipSegmentsStart(cut, 200)
        assertEquals(listOf(seg(200, 300), seg(500, 1000)), trimmed)
    }

    @Test
    fun `cut removes exactly the selected range`() {
        val out = EditorEngine.cutSegments(listOf(seg(0, 1000)), 200, 400)
        assertEquals(listOf(seg(0, 200), seg(400, 1000)), out)
    }

    @Test
    fun `cut spanning multiple kept segments drops only overlapped parts`() {
        val kept = listOf(seg(0, 300), seg(500, 800))
        val out = EditorEngine.cutSegments(kept, 100, 600)
        assertEquals(listOf(seg(0, 100), seg(600, 800)), out)
    }

    @Test
    fun `cut outside kept range is a no-op`() {
        val kept = listOf(seg(100, 200))
        assertEquals(kept, EditorEngine.cutSegments(kept, 300, 400))
    }

    @Test
    fun `split produces two adjacent segments`() {
        val (split, out) = EditorEngine.splitSegments(listOf(seg(0, 1000)), 400)
        assertTrue(split)
        assertEquals(listOf(seg(0, 400), seg(400, 1000)), out)
    }

    @Test
    fun `split at boundaries or outside does nothing`() {
        val kept = listOf(seg(0, 1000))
        assertFalse(EditorEngine.splitSegments(kept, 0).first)
        assertFalse(EditorEngine.splitSegments(kept, 1000).first)
        assertFalse(EditorEngine.splitSegments(kept, 2000).first)
        assertEquals(kept, EditorEngine.splitSegments(kept, 2000).second)
    }

    @Test
    fun `cut then split then cut keeps count consistent`() {
        val cut = EditorEngine.cutSegments(listOf(seg(0, 10000)), 2000, 4000)
        assertEquals(listOf(seg(0, 2000), seg(4000, 10000)), cut)
        val (split, out) = EditorEngine.splitSegments(cut, 6000)
        assertTrue(split)
        assertEquals(listOf(seg(0, 2000), seg(4000, 6000), seg(6000, 10000)), out)
        val cutAgain = EditorEngine.cutSegments(out, 5000, 7000)
        assertEquals(
            listOf(seg(0, 2000), seg(4000, 5000), seg(7000, 10000)),
            cutAgain
        )
    }
}
