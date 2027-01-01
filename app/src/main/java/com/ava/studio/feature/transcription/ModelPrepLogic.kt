package com.ava.studio.feature.transcription

/**
 * منطق خالص تلهمتری دانلود (Issue #7 §1): سرعت واقعی با میانگین‌گیری نمایی
 * و ETA فقط وقتی دادهٔ کافی و قابل‌اتکا وجود دارد. هیچ عدد ساختگیای اینجا
 * تولید نمی‌شود؛ همهٔ ورودی‌ها واقعی‌اند (زمان دیوارِ ساعت + بایت واقعی روی سیم).
 */
internal class ModelPrepLogic(
    /** حداقل طول پنجرهٔ نمونه‌برداری برای اعتماد به ETA (میلی‌ثانیه). */
    private val etaMinSampleMs: Long = 1_500L,
    /** ضریب هموارسازی نمایی سرعت. */
    private val emaAlpha: Double = 0.35,
    /** سقف نمایش ETA (ثانیه) — مقدار واقعی است، فقط برای نمایش محدود می‌شود. */
    private val maxEtaSeconds: Int = 3 * 3600
) {
    data class Snapshot(
        /** سرعت میانگین‌گرفته‌شده (بایت بر ثانیه). */
        val speedBps: Long,
        /** ثانیهٔ باقی‌ماندهٔ واقعی، یا null یعنی «در حال محاسبهٔ زمان باقیمانده». */
        val etaSeconds: Int?
    )

    private var initialized = false
    private var firstSampleMs = 0L
    private var lastSampleMs = 0L
    private var lastSampleBytes = 0L
    private var emaSpeed = 0.0
    private var samples = 0

    /** شروع پنجرهٔ تازه (بعد از pause/resume یا restart دانلود). */
    fun reset() {
        initialized = false
        firstSampleMs = 0L
        lastSampleMs = 0L
        lastSampleBytes = 0L
        emaSpeed = 0.0
        samples = 0
    }

    /**
     * یک نمونهٔ واقعی ثبت می‌کند. Snapshot سرعت را به‌محض داشتن یک بازهٔ معتبر
     * برمی‌گرداند؛ ETA فقط وقتی پنجرهٔ نمونه‌برداری به‌قدر کافی طولانی شده باشد
     * و حجم کل معتبر باشد مقدار می‌گیرد، وگرنه null می‌ماند.
     */
    fun sample(atMs: Long, bytesSoFar: Long, totalBytes: Long): Snapshot? {
        if (!initialized) {
            initialized = true
            firstSampleMs = atMs
            lastSampleMs = atMs
            lastSampleBytes = bytesSoFar
            return null
        }
        val dtMs = atMs - lastSampleMs
        if (dtMs <= 0L) return null
        val db = bytesSoFar - lastSampleBytes
        if (db > 0L) {
            val instantBps = db * 1000.0 / dtMs
            emaSpeed = if (samples == 0) instantBps
            else emaAlpha * instantBps + (1.0 - emaAlpha) * emaSpeed
            samples++
        }
        lastSampleMs = atMs
        lastSampleBytes = bytesSoFar
        val speedBps = emaSpeed.toLong()
        if (speedBps <= 0L) return null
        val trusted = (atMs - firstSampleMs) >= etaMinSampleMs && samples >= 2
        val etaSeconds = if (trusted && totalBytes > 0L && bytesSoFar in 1 until totalBytes) {
            val remainingBytes = totalBytes - bytesSoFar
            val eta = (remainingBytes / speedBps.toDouble()).toLong()
            eta.coerceIn(0L, maxEtaSeconds.toLong()).toInt()
        } else {
            null
        }
        return Snapshot(speedBps = speedBps, etaSeconds = etaSeconds)
    }
}
