package com.ava.studio.acceptance

import com.ava.studio.data.billing.BillingGate
import com.ava.studio.data.billing.BillingOutcome
import com.ava.studio.data.billing.GateDecision
import java.util.UUID

/**
 * Fake همیشه‌اجازه برای تست‌های پذیرش نیتیو: پیپلاین ASR باید بدون حساب/سرور
 * هم قابل تست باشد؛ رفتار مالی واقعی توسط BillingFlowTest و
 * AvaServerHttpE2ETest (JVM) پوشش داده می‌شود.
 */
class AlwaysAllowBillingGate : BillingGate {
    override fun isLoggedIn(): Boolean = true
    override suspend fun gate(recordingId: String, durationSeconds: Long, sourceType: String): GateDecision =
        GateDecision.RunOnline("test-" + UUID.randomUUID().toString(), 0, "test")
    override suspend fun finish(jobUuid: String, outcome: BillingOutcome, transcriptId: String?) { /* no-op */ }
    override suspend fun markResultSaved(jobUuid: String, transcriptId: String?) { /* no-op */ }
}
