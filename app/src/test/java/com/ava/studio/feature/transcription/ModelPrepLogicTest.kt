package com.ava.studio.feature.transcription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the pure download telemetry (Issue #7 §1):
 * real speed from real byte/time samples, ETA only when the window is
 * trustworthy, no fake numbers ever produced.
 */
class ModelPrepLogicTest {

    @Test
    fun `first sample produces no snapshot`() {
        val logic = ModelPrepLogic()
        assertNull(logic.sample(0L, 0L, 10_000L))
    }

    @Test
    fun `speed is computed from real byte deltas`() {
        val logic = ModelPrepLogic(etaMinSampleMs = 1_000L)
        logic.sample(0L, 0L, 100_000L)
        // 1 second passed, 20_000 bytes arrived → 20 KB/s
        val snap = logic.sample(1_000L, 20_000L, 100_000L)
        assertNotNull(snap)
        assertEquals(20_000L, snap!!.speedBps)
    }

    @Test
    fun `eta is null while the sample window is too short`() {
        val logic = ModelPrepLogic(etaMinSampleMs = 10_000L)
        logic.sample(0L, 0L, 100_000L)
        val snap = logic.sample(2_000L, 20_000L, 100_000L)
        assertNotNull(snap)
        assertNotNull(snap!!.speedBps)
        assertNull(snap.etaSeconds) // «در حال محاسبهٔ زمان باقیمانده»
    }

    @Test
    fun `eta appears only after a trustworthy window and stays real`() {
        val logic = ModelPrepLogic(etaMinSampleMs = 1_500L)
        logic.sample(0L, 0L, 100_000L)
        logic.sample(1_000L, 10_000L, 100_000L) // 10 KB/s
        val snap = logic.sample(2_000L, 20_000L, 100_000L) // still 10 KB/s
        assertNotNull(snap!!.etaSeconds)
        // remaining 80_000 bytes at 10 KB/s = 8 s (real, from real samples)
        assertEquals(8, snap.etaSeconds)
    }

    @Test
    fun `stalled connection yields no fake speed`() {
        val logic = ModelPrepLogic()
        logic.sample(0L, 0L, 100_000L)
        val snap = logic.sample(1_000L, 0L, 100_000L) // no bytes arrived
        // no invented speed: stays null until real bytes move again
        assertNull(snap)
    }

    @Test
    fun `completed transfer reports no eta`() {
        val logic = ModelPrepLogic(etaMinSampleMs = 0L)
        logic.sample(0L, 0L, 10_000L)
        val snap = logic.sample(1_000L, 10_000L, 10_000L) // everything arrived
        assertNotNull(snap)
        assertNull(snap!!.etaSeconds)
    }

    @Test
    fun `reset after resume restarts the window`() {
        val logic = ModelPrepLogic(etaMinSampleMs = 0L)
        logic.sample(0L, 0L, 100_000L)
        logic.sample(1_000L, 10_000L, 100_000L)
        logic.reset()
        assertNull(logic.sample(50_000L, 10_000L, 100_000L)) // resume point: fresh window
    }

    @Test
    fun `ema smooths a speed spike toward the real average`() {
        val logic = ModelPrepLogic(etaMinSampleMs = 0L, emaAlpha = 0.5)
        logic.sample(0L, 0L, 1_000_000L)
        logic.sample(1_000L, 10_000L, 1_000_000L) // 10 KB/s
        val snap = logic.sample(2_000L, 210_000L, 1_000_000L) // instant 200 KB/s
        // EMA(0.5): 0.5*200k + 0.5*10k = 105k — real smoothing, no clipping
        assertEquals(105_000L, snap!!.speedBps)
        assertTrue(snap.etaSeconds == null || snap.etaSeconds > 0)
    }
}
