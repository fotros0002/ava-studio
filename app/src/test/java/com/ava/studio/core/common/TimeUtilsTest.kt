package com.ava.studio.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the pure formatting helpers in [TimeUtils]. */
class TimeUtilsTest {

    @Test
    fun formatHmsRendersZeroPaddedClock() {
        assertEquals("00:00:00", TimeUtils.formatHms(0L))
        assertEquals("00:00:59", TimeUtils.formatHms(59_000L))
        assertEquals("00:01:01", TimeUtils.formatHms(61_000L))
        assertEquals("01:01:01", TimeUtils.formatHms(3_661_000L))
        assertEquals("25:00:00", TimeUtils.formatHms(25 * 3_600_000L))
    }

    @Test
    fun formatDurationDropsHoursWhenZero() {
        assertEquals("00:00", TimeUtils.formatDuration(0L))
        assertEquals("00:59", TimeUtils.formatDuration(59_000L))
        assertEquals("01:05", TimeUtils.formatDuration(65_000L))
        assertEquals("59:59", TimeUtils.formatDuration(3_599_000L))
    }

    @Test
    fun formatDurationKeepsHoursWhenPresent() {
        assertEquals("1:00:00", TimeUtils.formatDuration(3_600_000L))
        assertEquals("2:03:04", TimeUtils.formatDuration(2 * 3_600_000L + 3 * 60_000L + 4_000L))
    }

    @Test
    fun formatBytesUsesUnitBoundaries() {
        assertEquals("1023 B", TimeUtils.formatBytes(1023L))
        assertEquals("1.0 KB", TimeUtils.formatBytes(1024L))
        assertEquals("1.0 MB", TimeUtils.formatBytes(1L shl 20))
        assertEquals("1.00 GB", TimeUtils.formatBytes(1L shl 30))
    }

    @Test
    fun formatDateRendersUtcMiddayStamp() {
        // 2026-01-01T12:00:00Z — midday keeps the date stable in any UTC±12 timezone,
        // so the assertion holds on CI runners (UTC) and local machines alike.
        assertEquals("2026/01/01", TimeUtils.formatDate(1_767_268_800_000L))
    }

    @Test
    fun formatTimeRendersUtcMiddayClock() {
        assertEquals("12:00", TimeUtils.formatTime(1_767_268_800_000L))
    }

    @Test
    fun autoFileNameKeepsPrefixAndExtension() {
        val name = TimeUtils.autoFileName(prefix = "AVA", ext = "mp3")
        assertTrue("must start with AVA_", name.startsWith("AVA_"))
        assertTrue("must end with .mp3", name.endsWith(".mp3"))
    }
}
