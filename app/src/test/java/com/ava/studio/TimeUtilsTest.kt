package com.ava.studio

import com.ava.studio.core.common.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Test

/** Regression coverage for the timer/size/date formatting helpers. */
class TimeUtilsTest {

    @Test
    fun `formatHms renders zero as 00-00-00`() {
        assertEquals("00:00:00", TimeUtils.formatHms(0))
    }

    @Test
    fun `formatHms renders hours minutes and seconds`() {
        assertEquals("01:01:05", TimeUtils.formatHms(3_665_000))
        assertEquals("00:00:59", TimeUtils.formatHms(59_000))
        assertEquals("00:01:00", TimeUtils.formatHms(60_000))
        assertEquals("02:46:40", TimeUtils.formatHms(10_000_000))
    }

    @Test
    fun `formatHms truncates sub-second remainder`() {
        assertEquals("00:00:01", TimeUtils.formatHms(1_999))
    }

    @Test
    fun `formatHms of non-negative input is stable`() {
        val result = TimeUtils.formatHms(maxOf(0L, -1_500L))
        assertEquals("00:00:00", result)
    }

    @Test
    fun `formatDuration compact without hours`() {
        assertEquals("00:00", TimeUtils.formatDuration(0))
        assertEquals("00:09", TimeUtils.formatDuration(9_500))
        assertEquals("01:00", TimeUtils.formatDuration(60_000))
        assertEquals("59:59", TimeUtils.formatDuration(3_599_000))
    }

    @Test
    fun `formatDuration with hours`() {
        assertEquals("1:00:00", TimeUtils.formatDuration(3_600_000))
        assertEquals("25:30:59", TimeUtils.formatDuration(91_859_000))
    }

    @Test
    fun `formatBytes scales correctly`() {
        assertEquals("0 B", TimeUtils.formatBytes(0))
        assertEquals("512 B", TimeUtils.formatBytes(512))
        assertEquals("1.0 KB", TimeUtils.formatBytes(1024))
        assertEquals("1.5 KB", TimeUtils.formatBytes(1536))
        assertEquals("1.0 MB", TimeUtils.formatBytes(1024 * 1024))
        assertEquals("1.00 GB", TimeUtils.formatBytes(1024L * 1024 * 1024))
    }

    @Test
    fun `autoFileName keeps prefix and extension`() {
        val name = TimeUtils.autoFileName("AVA", "mp3")
        assert(name.startsWith("AVA_"))
        assert(name.endsWith(".mp3"))
    }
}
