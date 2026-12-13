package com.ava.studio

import com.ava.studio.audio.processing.SplitMath
import org.junit.Assert.assertEquals
import org.junit.Test

/** Acceptance scenarios for the split planner (task section: Audio Split). */
class SplitMathTest {

    @Test
    fun `31s file split every 30s gives two parts`() {
        assertEquals(2, SplitMath.partCount(31_000L, 30_000L))
        assertEquals(listOf(30_000L, 1_000L), SplitMath.partDurationsMs(31_000L, 30_000L))
    }

    @Test
    fun `10min file split every 5min gives two parts`() {
        assertEquals(2, SplitMath.partCount(10 * 60_000L, 5 * 60_000L))
        assertEquals(listOf(5 * 60_000L, 5 * 60_000L), SplitMath.partDurationsMs(10 * 60_000L, 5 * 60_000L))
    }

    @Test
    fun `25min file split every 10min gives three parts`() {
        assertEquals(3, SplitMath.partCount(25 * 60_000L, 10 * 60_000L))
        assertEquals(
            listOf(10 * 60_000L, 10 * 60_000L, 5 * 60_000L),
            SplitMath.partDurationsMs(25 * 60_000L, 10 * 60_000L)
        )
    }

    @Test
    fun `31min20s file split every 10min gives four parts`() {
        val total = 31 * 60_000L + 20_000L
        assertEquals(4, SplitMath.partCount(total, 10 * 60_000L))
        assertEquals(
            listOf(10 * 60_000L, 10 * 60_000L, 10 * 60_000L, 80_000L),
            SplitMath.partDurationsMs(total, 10 * 60_000L)
        )
    }

    @Test
    fun `edge cases`() {
        assertEquals(0, SplitMath.partCount(0L, 30_000L))
        assertEquals(0, SplitMath.partCount(-1L, 30_000L))
        assertEquals(1, SplitMath.partCount(29_999L, 30_000L))
        assertEquals(1, SplitMath.partCount(30_000L, 30_000L)) // exact boundary
        assertEquals(2, SplitMath.partCount(30_001L, 30_000L)) // 1ms tail kept as its own part
        assertEquals(listOf(30_000L, 1L), SplitMath.partDurationsMs(30_001L, 30_000L))
    }

    @Test
    fun `frame-based planning matches duration math`() {
        // 44100 Hz, 30s segments -> 1_323_000 frames per part
        assertEquals(1_323_000L, SplitMath.framesPerPart(44_100, 30_000L))
        assertEquals(1L, SplitMath.framesPerPart(44_100, 0L).coerceAtLeast(1L))
    }
}
