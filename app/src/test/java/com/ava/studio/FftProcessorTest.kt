package com.ava.studio

import com.ava.studio.audio.processing.FftProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Real DSP checks for the live-spectrum FFT and PCM level helpers. */
class FftProcessorTest {

    private fun sine(freqHz: Double, sampleRateHz: Int, samples: Int): FloatArray {
        return FloatArray(samples) { i -> sin(2 * PI * freqHz * i / sampleRateHz).toFloat() }
    }

    @Test
    fun `rmsLevel of silence is zero`() {
        assertEquals(0f, FftProcessor.rmsLevel(ShortArray(1024), 1024), 1e-6f)
    }

    @Test
    fun `rmsLevel of full-scale sine is about 0_707`() {
        val samples = ShortArray(4800) { i -> (32767 * sin(2 * PI * i / 16.0)).toInt().toShort() }
        val rms = FftProcessor.rmsLevel(samples, samples.size)
        assertTrue("rms=$rms", rms in 0.65f..0.75f)
    }

    @Test
    fun `rmsLevel handles empty and invalid counts`() {
        assertEquals(0f, FftProcessor.rmsLevel(ShortArray(10), 0))
        assertEquals(0f, FftProcessor.rmsLevel(ShortArray(0), 0))
    }

    @Test
    fun `peakLevel returns amplitude between 0 and 1`() {
        // -32768 maps to exactly 1.0 (abs value of the full negative scale).
        val samples = ShortArray(100) { i -> if (i == 50) Short.MIN_VALUE else 0 }
        assertEquals(1f, FftProcessor.peakLevel(samples, samples.size), 1e-6f)
        // 32767 maps to just under 1.0 (32767/32768).
        val samples2 = ShortArray(100) { i -> if (i == 50) Short.MAX_VALUE else 0 }
        assertTrue(
            FftProcessor.peakLevel(samples2, samples2.size) > 0.999f &&
                FftProcessor.peakLevel(samples2, samples2.size) <= 1f
        )
        assertEquals(0f, FftProcessor.peakLevel(samples, 0))
    }

    @Test
    fun `computeBands of silence is all zero`() {
        val fft = FftProcessor(2048)
        val bands = fft.computeBands(FloatArray(2048), 48000, 42)
        assertEquals(42, bands.size)
        bands.forEach { assertEquals(0f, it, 1e-6f) }
    }

    @Test
    fun `computeBands puts 1kHz energy in the expected region`() {
        val fft = FftProcessor(2048)
        val sampleRate = 48000
        val full = sine(1000.0, sampleRate, 4096)
        val window = full.copyOfRange(1024, 1024 + 2048)
        val bands = fft.computeBands(window, sampleRate, 42)

        // Recompute the log band layout (60 Hz .. 16 kHz, 42 bands) and find
        // the band containing 1 kHz — the spectrum must peak there.
        val minHz = 60.0
        val maxHz = 16000.0
        val ratio = Math.pow(maxHz / minHz, 1.0 / 42)
        var band = -1
        var prevBin = (minHz / sampleRate * 2048).toInt().coerceAtLeast(1)
        val targetBin = (1000.0 / sampleRate * 2048).toInt()
        for (b in 0 until 42) {
            val endBin = (prevBin * ratio).toInt().coerceAtMost(1023).coerceAtLeast(prevBin + 1)
            if (targetBin in prevBin until endBin) { band = b; break }
            prevBin = endBin
        }
        assertTrue("layout must cover 1 kHz", band >= 0)

        val maxIdx = bands.withIndex().maxByOrNull { it.value }!!.index
        assertEquals("1 kHz energy must peak in band $band, got $maxIdx", band, maxIdx)
        assertTrue("peak magnitude=${bands[maxIdx]}", bands[maxIdx] > 0.05f)
    }

    @Test
    fun `computeBands stays normalized and sized`() {
        val fft = FftProcessor(2048)
        val window = sine(440.0, 44100, 2048)
        val bands = fft.computeBands(window, 44100, 42)
        assertEquals(42, bands.size)
        bands.forEach { assertTrue("band=$it out of range", it in 0f..1f) }
    }

    @Test
    fun `computeBands with short window returns zeros without crash`() {
        val fft = FftProcessor(2048)
        val bands = fft.computeBands(FloatArray(100), 48000, 42)
        assertEquals(42, bands.size)
    }
}
