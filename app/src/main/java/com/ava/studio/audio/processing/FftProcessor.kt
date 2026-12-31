package com.ava.studio.audio.processing

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Real FFT analysis for the live spectrum view.
 * Iterative radix-2 Cooley–Tukey with a Hann window; runs off the main thread
 * inside the audio engine.
 */
class FftProcessor(private val windowSize: Int = 2048) {

    private val hann = FloatArray(windowSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (windowSize - 1)))).toFloat()
    }
    private val re = FloatArray(windowSize)
    private val im = FloatArray(windowSize)

    /**
     * @param samples latest PCM window (mono floats, 0..1)
     * @param sampleRateHz input sample rate
     * @param bandCount number of output bands (log-spaced)
     * @return bands normalized to 0..1
     */
    fun computeBands(
        samples: FloatArray,
        sampleRateHz: Int,
        bandCount: Int
    ): FloatArray {
        val n = windowSize
        if (samples.size < n) return FloatArray(bandCount)

        for (i in 0 until n) {
            re[i] = samples[i] * hann[i]
            im[i] = 0f
        }
        fft(re, im)

        // Log-spaced band grouping between ~60 Hz and ~16 kHz (voice-centric)
        val minHz = 60.0
        val maxHz = minOf(16000.0, sampleRateHz / 2.0)
        val bins = FloatArray(bandCount)
        var prevBin = (minHz / sampleRateHz * n).toInt().coerceAtLeast(1)
        val ratio = (maxHz / minHz).powSafe(1.0 / bandCount)

        for (b in 0 until bandCount) {
            val endBin = (prevBin * ratio).toInt().coerceAtMost(n / 2 - 1).coerceAtLeast(prevBin + 1)
            var maxMag = 0f
            var bin = prevBin
            while (bin < endBin && bin < n / 2) {
                val mag = kotlin.math.sqrt(re[bin] * re[bin] + im[bin] * im[bin])
                if (mag > maxMag) maxMag = mag
                bin++
            }
            // normalize (window gain ~0.5, FFT sum scaling)
            bins[b] = (maxMag / (n / 4f)).coerceIn(0f, 1f)
            prevBin = endBin
        }
        return bins
    }

    private fun Double.powSafe(exp: Double): Double = Math.pow(this, exp)

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        // bit reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wRe = cos(ang).toFloat()
            val wIm = sin(ang).toFloat()
            val half = len shr 1
            for (i in 0 until n step len) {
                var curRe = 1f
                var curIm = 0f
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * curRe - im[i + k + half] * curIm
                    val vIm = re[i + k + half] * curIm + im[i + k + half] * curRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nRe
                }
            }
            len = len shl 1
        }
    }

    companion object {
        /** Fast RMS level (0..1) for short PCM input. */
        fun rmsLevel(samples: ShortArray, count: Int): Float {
            if (count <= 0) return 0f
            var acc = 0.0
            for (i in 0 until count) {
                val v = samples[i] / 32768.0
                acc += v * v
            }
            return kotlin.math.sqrt(acc / count).toFloat().coerceIn(0f, 1f)
        }

        fun peakLevel(samples: ShortArray, count: Int): Float {
            if (count <= 0) return 0f
            var m = 0
            for (i in 0 until count) {
                val v = kotlin.math.abs(samples[i].toInt())
                if (v > m) m = v
            }
            return (m / 32768f).coerceIn(0f, 1f)
        }
    }
}
