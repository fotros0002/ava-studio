package com.ava.studio.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TimeUtils {

    /** HH:MM:SS — exact live recording timer format. */
    fun formatHms(ms: Long): String {
        val totalSeconds = ms / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    /** Compact duration: MM:SS or HH:MM:SS. */
    fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }

    fun formatDate(epochMs: Long): String =
        SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(epochMs))

    fun formatTime(epochMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date(epochMs))

    fun formatDateTime(epochMs: Long): String =
        SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.US).format(Date(epochMs))

    /**
     * Redesign 2026-12-14 — friendly day label for the Recent Recordings rows
     * (reference art shows "Today • …"). today → امروز, yesterday → دیروز,
     * otherwise the plain date.
     */
    fun relativeDayLabel(epochMs: Long): String {
        val cal = java.util.Calendar.getInstance()
        val nowDay: Int = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val nowYear: Int = cal.get(java.util.Calendar.YEAR)
        cal.timeInMillis = epochMs
        val thenDay: Int = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val thenYear: Int = cal.get(java.util.Calendar.YEAR)
        return when {
            thenYear == nowYear && thenDay == nowDay -> "امروز"
            thenYear == nowYear && thenDay == nowDay - 1 -> "دیروز"
            else -> formatDate(epochMs)
        }
    }

    fun autoFileName(prefix: String = "AVA", ext: String): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        return "${prefix}_$stamp.$ext"
    }
}
