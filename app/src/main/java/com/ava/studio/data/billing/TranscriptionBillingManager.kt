package com.ava.studio.data.billing

import com.ava.studio.core.network.ApiOutcome
import com.ava.studio.core.security.SessionManager
import com.ava.studio.core.security.SessionState
import com.ava.studio.data.local.OfflineEvent
import com.ava.studio.data.local.OfflineLeaseStore
import com.ava.studio.data.local.OfflineState
import com.ava.studio.data.local.PendingJob
import com.ava.studio.data.local.PendingJobsStore
import com.ava.studio.data.remote.ApiService
import com.ava.studio.data.remote.dto.SyncRequest
import com.ava.studio.data.remote.dto.SyncEventDto
import com.ava.studio.data.repository.ApiAccountRepository
import com.ava.studio.data.repository.ApiOfflineRepository
import com.ava.studio.data.repository.ApiUsageRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** تصمیم گیت billing — قرارداد TRANSCRIPTION_USAGE_FLOW. */
sealed interface GateDecision {
    /** رزرو موفق سمت سرور — پردازش محلی مجاز؛ job باید finish بگیرد. */
    data class RunOnline(val jobUuid: String, val minutesCost: Int, val source: String) : GateDecision
    /** آفلاین با lease معتبر — رویداد در صف sync ثبت شد. */
    data class RunOffline(val jobUuid: String, val eventUuid: String) : GateDecision
    object NeedLogin : GateDecision
    object NeedCredit : GateDecision
    object DeviceNotActive : GateDecision
    object OfflineBlocked : GateDecision
    data class Blocked(val message: String) : GateDecision

    fun userMessage(): String = when (this) {
        is RunOnline -> "تبدیل آغاز شد (مصرف: $minutesCost دقیقه، منبع: $source)."
        is RunOffline -> "تبدیل آفلاین با مجوز ذخیره‌شده آغاز شد."
        NeedLogin -> "برای تبدیل صوت به متن، ابتدا وارد حساب شوید."
        NeedCredit -> "اعتبار کافی برای این تبدیل موجود نیست؛ از بخش «حساب» پلن یا بسته تهیه کنید."
        DeviceNotActive -> "این دستگاه برای مصرف فعال نیست؛ از بخش «حساب» دستگاه را فعال کنید."
        OfflineBlocked -> "بدون اتصال شبکه و بدون مجوز آفلاین معتبر، تبدیل ممکن نیست. ضبط همچنان آزاد است."
        is Blocked -> message
    }
}

/** نتیجهٔ نهایی پردازش محلی که باید به سرور اعلام شود. */
sealed interface BillingOutcome {
    object Completed : BillingOutcome
    data class Failed(val reason: String) : BillingOutcome
}

/**
 * حلقهٔ billing تبدیل صوت — هستهٔ مأموریت §7.
 *
 * چرخهٔ کامل: gate (رزرو/آفلاین) → پردازش کاملاً محلی → finish (complete/fail).
 *
 * قواعد قطعی:
 * - هیچ کسری/کسر محلی انجام نمی‌شود؛ عملیات مالی فقط با تأیید HTTP سرور نهایی است.
 * - همهٔ فراخوانی‌های مالی idempotent هستند (X-Idempotency-Key مشتق از job_uuid)
 *   → تکرار پس از قطعی/کرش هرگز دوباره پول کم نمی‌کند.
 * - بین reserve و complete هیچ تماس دیگری با سرور زده نمی‌شود (پردازش پاک).
 * - کرش بین reserve و نتیجه: [recoverPending] در استارت تصمیم درست می‌گیرد.
 */
@Singleton
class TranscriptionBillingManager @Inject constructor(
    private val session: SessionManager,
    private val usage: ApiUsageRepository,
    private val account: ApiAccountRepository,
    private val offline: ApiOfflineRepository,
    private val pendingJobs: PendingJobsStore,
    private val leaseStore: OfflineLeaseStore
) : BillingGate {
    private val gateMutex = Mutex()
    private val finishMutex = Mutex()

    // ───────────────────────────── gate ─────────────────────────────

    /**
     * پیش از پردازش پولی (پس از decode محلی با مدت دقیق، پیش از ASR):
     * تصمیمِ RUN را برمی‌گرداند یا مسیر UI لازم را علامت می‌زند.
     * `recordingId` برای بازیابی رزروِ نیمه‌کاره همان پردازش است (resume).
     */
    override suspend fun gate(
        recordingId: String,
        durationSeconds: Long,
        sourceType: String
    ): GateDecision = gateMutex.withLock {
        // ۱) رزرو نیمه‌کارهٔ همان ضبط (resume پس از کرش/قطع) → بدون رزرو دوباره
        pendingJobs.byRecording(recordingId)?.let { pending ->
            if (pending.state == PendingJob.RESERVED) {
                return@withLock GateDecision.RunOnline(pending.jobUuid, pending.minutesCost, "resumed")
            }
        }

        // ۲) نشست
        if (session.state.value !is SessionState.LoggedIn) return@withLock GateDecision.NeedLogin

        // ۳) نمای سرور — مرجع محاسبات (قرارداد: اپ محاسبه تجاری نمی‌کند)
        when (val ent = account.entitlements()) {
            is ApiOutcome.NoNetwork -> return@withLock offlineDecision(durationSeconds, sourceType)
            is ApiOutcome.Failure -> {
                if (ent.error.isBlocked) return@withLock GateDecision.Blocked(ent.error.message)
                if (ent.error.http in 500..599) return@withLock offlineDecision(durationSeconds, sourceType)
                return@withLock GateDecision.Blocked(ent.error.message)
            }
            is ApiOutcome.BadResponse -> return@withLock offlineDecision(durationSeconds, sourceType)
            is ApiOutcome.Success -> {
                if (!ent.data.canTranscribe) return@withLock GateDecision.NeedCredit
            }
        }

        // ۴) رزرو
        val jobUuid = ApiService.newUuid()
        when (val res = usage.reserve(jobUuid, durationSeconds, sourceType)) {
            is ApiOutcome.Success -> {
                pendingJobs.upsert(
                    PendingJob(
                        jobUuid = jobUuid,
                        recordingId = recordingId,
                        durationSeconds = durationSeconds,
                        sourceType = sourceType,
                        minutesCost = res.data.minutesCost,
                        state = PendingJob.RESERVED
                    )
                )
                GateDecision.RunOnline(jobUuid, res.data.minutesCost, res.data.source)
            }
            is ApiOutcome.Failure -> when {
                res.error.isInsufficientCredit -> GateDecision.NeedCredit
                res.error.isDeviceNotActive -> GateDecision.DeviceNotActive
                res.error.code == "VALIDATION_FAILED" -> GateDecision.Blocked(res.error.message)
                else -> offlineDecision(durationSeconds, sourceType)
            }
            is ApiOutcome.NoNetwork -> offlineDecision(durationSeconds, sourceType)
            is ApiOutcome.BadResponse -> offlineDecision(durationSeconds, sourceType)
        }
    }

    /** مسیر آفلاین: lease معتبر؟ سقف محلی اجازه می‌دهد؟ */
    private suspend fun offlineDecision(durationSeconds: Long, sourceType: String): GateDecision {
        val s = leaseStore.current()
        if (!isLeaseUsable(s)) return GateDecision.OfflineBlocked
        val jobUuid = ApiService.newUuid()
        val event = OfflineEvent(
            eventUuid = ApiService.newUuid(),
            jobUuid = jobUuid,
            durationSeconds = durationSeconds,
            occurredAt = offlineNow(),
            sourceType = sourceType
        )
        return if (leaseStore.enqueueEvent(event)) {
            GateDecision.RunOffline(jobUuid, event.eventUuid)
        } else {
            GateDecision.OfflineBlocked
        }
    }

    // ───────────────────────────── finish ─────────────────────────────

    /**
     * پایان پردازش — اعلام به سرور با همان کلید idempotent.
     * شکست شبکه → صف [PendingJobsStore] → UsageSyncWorker تکرار می‌کند.
     */
    override suspend fun finish(jobUuid: String, outcome: BillingOutcome, transcriptId: String?) =
        finishMutex.withLock {
            val pending = pendingJobs.byUuid(jobUuid) ?: return@withLock
            when (outcome) {
                BillingOutcome.Completed -> {
                    pendingJobs.markResultSaved(jobUuid, transcriptId)
                    when (val res = usage.complete(jobUuid)) {
                        is ApiOutcome.Success -> pendingJobs.remove(jobUuid)
                        is ApiOutcome.Failure -> when (res.error.code) {
                            "JOB_ALREADY_FINALIZED" -> pendingJobs.remove(jobUuid)
                            "RESERVATION_EXPIRED" -> pendingJobs.transition(
                                jobUuid, PendingJob.FAILED_FINAL, res.error.code
                            )
                            else -> pendingJobs.transition(jobUuid, PendingJob.COMPLETE_PENDING, res.error.code)
                        }
                        is ApiOutcome.NoNetwork, is ApiOutcome.BadResponse ->
                            pendingJobs.transition(jobUuid, PendingJob.COMPLETE_PENDING)
                    }
                }
                is BillingOutcome.Failed -> {
                    when (val res = usage.fail(jobUuid, outcome.reason)) {
                        is ApiOutcome.Success -> pendingJobs.remove(jobUuid)
                        is ApiOutcome.Failure -> when (res.error.code) {
                            "JOB_ALREADY_FINALIZED" -> pendingJobs.remove(jobUuid)
                            else -> pendingJobs.transition(jobUuid, PendingJob.FAIL_PENDING, res.error.code)
                        }
                        is ApiOutcome.NoNetwork, is ApiOutcome.BadResponse ->
                            pendingJobs.transition(jobUuid, PendingJob.FAIL_PENDING)
                    }
                }
            }
        }

    // ───────────────────────────── recovery ─────────────────────────────

    /**
     * بازیابی پس از کرش/استارت (قرارداد: بدون از دست رفتن اعتبار).
     *  - RESERVED + نتیجه ذخیره نشده → fail (بازگشت کامل اعتبار)
     *  - RESERVED + نتیجه ذخیره شده یا COMPLETE_PENDING → complete (کسر یک‌بار)
     *  - FAIL_PENDING → fail
     * خطای شبکه: به حالت صف برمی‌گردد تا WorkManager ادامه دهد.
     */
    suspend fun recoverPending() {
        for (job in pendingJobs.activeJobs()) {
            when (job.state) {
                PendingJob.RESERVED -> {
                    if (job.resultSaved) {
                        finish(job.jobUuid, BillingOutcome.Completed, job.transcriptId)
                    } else {
                        finish(job.jobUuid, BillingOutcome.Failed("app_recovered_unfinished"), job.transcriptId)
                    }
                }
                PendingJob.COMPLETE_PENDING -> finish(job.jobUuid, BillingOutcome.Completed, job.transcriptId)
                PendingJob.FAIL_PENDING -> finish(job.jobUuid, BillingOutcome.Failed(job.lastError ?: "pending_fail"), job.transcriptId)
            }
        }
    }

    // ───────────────────────────── offline sync ─────────────────────────────

    /**
     * یک batch (≤200 رویداد) از صف آفلاین به سرور می‌فرستد.
     * خروجی: تعداد پذیرفته‌شده / تعداد rejected (برای گزارش UI).
     * SYNC_REPLAY → batch بعدی با UUID جدید (قرارداد §2.6).
     */
    suspend fun syncOfflineEvents(): Pair<Int, Int> {
        val s = leaseStore.current()
        val lease = s.lease ?: return 0 to 0
        if (!isLeaseUsable(s)) return 0 to 0
        val events = leaseStore.pendingEvents(200)
        if (events.isEmpty()) return 0 to 0
        val batchUuid = ApiService.newUuid()
        leaseStore.markBatchSent(batchUuid)
        val request = SyncRequest(
            leaseUuid = lease.leaseUuid,
            batchUuid = batchUuid,
            events = events.map {
                SyncEventDto(it.eventUuid, it.jobUuid, it.durationSeconds, it.occurredAt, it.sourceType)
            }
        )
        return when (val res = offline.sync(request, "sync:$batchUuid")) {
            is ApiOutcome.Success -> {
                val rejectedUuids = res.data.rejectedEvents.map { it.eventUuid }.toSet()
                val acceptedUuids = events.map { it.eventUuid } - rejectedUuids
                val consumed = res.data.leaseConsumedMinutes ?: res.data.consumedMinutes ?: s.serverConsumedMinutes
                leaseStore.onSyncAccepted(acceptedUuids.toList(), consumed)
                res.data.acceptedEvents to res.data.rejectedEvents.size
            }
            is ApiOutcome.Failure -> {
                leaseStore.clearPendingBatch()
                0 to 0
            }
            is ApiOutcome.NoNetwork, is ApiOutcome.BadResponse -> 0 to 0
        }
    }

    /** صدور/تمدید lease — امضا سمت اپ تأیید می‌شود؛ امضای نامعتبر ذخیره نمی‌شود. */
    suspend fun renewLease(): Boolean {
        if (session.state.value !is SessionState.LoggedIn) return false
        return when (val res = offline.requestLease()) {
            is ApiOutcome.Success -> leaseStore.saveLease(res.data)
            else -> false
        }
    }

    // ───────────────────────────── helpers ─────────────────────────────

    /** بررسی سریع نشست — برای پیش‌نرخ UI/پایپ‌لاین بدون تماس شبکه. */
    override fun isLoggedIn(): Boolean = session.state.value is SessionState.LoggedIn

    /**
     * ثبت «نتیجهٔ محلی ذخیره شد» روی دیسک، بلافاصله پس از پایدار شدن transcript
     * و **قبل از** هر اعلام مالی — اگر کرش بین این نقطه و complete رخ دهد،
     * بازیابی درست مسیر complete را می‌گیرد نه fail.
     */
    override suspend fun markResultSaved(jobUuid: String, transcriptId: String?) {
        pendingJobs.markResultSaved(jobUuid, transcriptId)
    }

    /**
     * lease قابل استفاده؟ امضای معتبر (در load تأیید شده) + انقضای **payload امضاشده**.
     * تلورانس ساعت دستگاه با سرور اعمال می‌شود (۱ ساعت)؛ اپ انقضای خام را چک می‌کند.
     */
    private fun isLeaseUsable(s: OfflineState): Boolean {
        val lease = s.lease ?: return false
        if (!s.signatureVerified) return false
        if (!com.ava.studio.core.security.OfflineLeaseVerifier.isSupportedAlgorithm(lease.algorithm)) return false
        // انقضا از payload امضاشده — نه فیلد نمایشی پاکت
        return s.payloadExpiresAtMs > System.currentTimeMillis()
    }

    /** occurred_at در همان فرمت سرور «Y-m-d H:i:s» به وقت Asia/Tehran. */
    private fun offlineNow(): String =
        java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Tehran"))
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
}
