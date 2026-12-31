package com.ava.studio.data.billing

/**
 * لایهٔ گیت billing که [com.ava.studio.feature.transcription.TranscriptionOrchestrator]
 * به آن وابسته است (Interface Segregation برای تست‌پذیری: تست‌های پذیرشِ نیتیو
 * با fake «همیشه‌اجازه» پیپلاین ASR را بدون سرور می‌رانند؛ پیاده‌سازی واقعی
 * [TranscriptionBillingManager] قرارداد کامل reserve/complete/fail را اجرا می‌کند).
 */
interface BillingGate {
    /** بررسی سریع نشست — پیش‌نرخ قبل از دانلود مدل‌ها. */
    fun isLoggedIn(): Boolean

    /** تصمیم RUN قبل از پردازش پولی — قرارداد TRANSCRIPTION_USAGE_FLOW. */
    suspend fun gate(recordingId: String, durationSeconds: Long, sourceType: String): GateDecision

    /** اعلام نتیجهٔ محلی به سرور (complete/fail idempotent). */
    suspend fun finish(jobUuid: String, outcome: BillingOutcome, transcriptId: String?)

    /** ثبت «نتیجهٔ محلی ذخیره شد» پیش از اعلام مالی (ضد از دست رفتن اعتبار). */
    suspend fun markResultSaved(jobUuid: String, transcriptId: String?)
}
