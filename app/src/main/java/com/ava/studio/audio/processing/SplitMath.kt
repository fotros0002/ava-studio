package com.ava.studio.audio.processing

import kotlin.math.ceil
import kotlin.math.min

/**
 * Pure split arithmetic (no Android deps) so the part count/duration preview
 * in the UI and the actual splitting logic can never drift apart, and the
 * acceptance scenarios are unit-testable on the JVM.
 */
object SplitMath {

    /** Number of parts produced for a total duration split every [segmentMs]. */
    fun partCount(totalDurationMs: Long, segmentMs: Long): Int {
        if (totalDurationMs <= 0L || segmentMs <= 0L) return 0
        return ceil(totalDurationMs.toDouble() / segmentMs).toInt()
    }

    /**
     * Duration of each part in ms. The last part keeps the remainder — it is
     * never dropped, however short it is.
     */
    fun partDurationsMs(totalDurationMs: Long, segmentMs: Long): List<Long> {
        val count = partCount(totalDurationMs, segmentMs)
        if (count == 0) return emptyList()
        val durations = ArrayList<Long>(count)
        var remaining = totalDurationMs
        repeat(count) {
            val d = min(remaining, segmentMs)
            durations += d
            remaining -= d
        }
        return durations
    }

    /** Exact PCM-frame duration of one part (used by the streaming splitter). */
    fun framesPerPart(sampleRateHz: Int, segmentMs: Long): Long =
        (sampleRateHz.toLong() * segmentMs / 1000L).coerceAtLeast(1L)
}
