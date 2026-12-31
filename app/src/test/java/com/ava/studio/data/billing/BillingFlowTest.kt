package com.ava.studio.data.billing

import com.ava.studio.core.device.DeviceIdProvider
import com.ava.studio.core.network.ApiClient
import com.ava.studio.core.network.ApiConfig
import com.ava.studio.core.security.OfflineLeaseVerifier
import com.ava.studio.core.security.SessionManager
import com.ava.studio.data.local.OfflineEvent
import com.ava.studio.data.local.OfflineLeaseStore
import com.ava.studio.data.local.PendingJob
import com.ava.studio.data.local.PendingJobsStore
import com.ava.studio.data.remote.ApiService
import com.ava.studio.data.repository.ApiAccountRepository
import com.ava.studio.data.repository.ApiAuthRepository
import com.ava.studio.data.repository.ApiOfflineRepository
import com.ava.studio.data.repository.ApiPaymentRepository
import com.ava.studio.data.repository.ApiUsageRepository
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * چرخهٔ billing با سرور Mock واقعی (OkHttp MockWebServer) — رفتار قراردادی:
 * رزرو → پردازش محلی → complete/fail idempotent؛ قطعی شبکه → صف → بازیابی.
 * امضای lease با fixture واقعی سرور تأیید می‌شود.
 */
class BillingFlowTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var files: File
    private lateinit var apiConfig: ApiConfig
    private lateinit var session: SessionManager
    private lateinit var billing: TranscriptionBillingManager
    private lateinit var pendingJobs: PendingJobsStore
    private lateinit var offlineStore: OfflineLeaseStore

    // کنترل پاسخ‌های Mock از هر تست
    private val canTranscribe = AtomicReference(true)
    private val reserveStatus = AtomicReference(200)
    private val completeStatus = AtomicReference(200)
    private val failStatus = AtomicReference(200)
    private val seenIdemKeys = AtomicReference(mutableListOf<Pair<String, String>>()) // (path, header)
    private val completeCallCount = java.util.concurrent.atomic.AtomicInteger()

    // fixture واقعی سرور (بخش OfflineLeaseVerifierTest) — payload امضاشدهٔ اصلی؛
    // تاریخ 2027 هنوز معتبر است تا سقف/انقضا هم از همین payload تأییدشده خوانده شود
    private val realLeasePayload =
        """{"device_id":3,"expires_at":"2027-01-07 20:07:09","issued_at":"2026-12-31 20:07:09","lease_uuid":"0b5141e8-4395-4993-9a45-3b8b8d161c10","quota_minutes":120,"user_id":3,"v":1}"""
    private val realLeaseSignature = "CgkTk0/gm2J6tMKlbS/n/0rok7Se8pxE8EeKEAlqYJXjlC1aMA2dyj4fASDaWfn4P0DzqcSLWsr1NwEOyZgfAA=="
    private val realLeasePublicKey = "tCy7A0XoUN609VUADlBH3UZhv0P2FhWwFUrPU+iNLMY="

    @Before
    fun setUp() {
        server = MockWebServer()
        fun jsonOk(dataJson: String): MockResponse = MockResponse().setBody(
            """{"success":true,"data":$dataJson,"error":null,"meta":{"request_id":"m1"}}"""
        ).setHeader("Content-Type", "application/json")
        fun jsonErr(code: Int, errorJson: String): MockResponse = MockResponse().setResponseCode(code).setBody(
            """{"success":false,"data":null,"error":$errorJson,"meta":{"request_id":"m2"}}"""
        ).setHeader("Content-Type", "application/json")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: "/"
                val idem = request.getHeader("X-Idempotency-Key")
                if (idem != null) {
                    seenIdemKeys.get().add(path.substringAfterLast('/') to idem)
                }
                return when {
                    path.endsWith("/entitlements") -> jsonOk(
                        """{"account":{"id":7,"phone":"09300000000","status":"active"},
                           "license":{"valid":true,"status":"issued"},
                           "subscription":null,
                           "purchased_credit":{"minutes":0,"reserved":0,"available":0,"expires_at":null},
                           "gift_credit":{"units_total":5,"units_remaining":4,"expires_at":null,"status":"active"},
                           "device":{"id":1,"uuid":"u","status":"active"},"offline":null,
                           "can_transcribe":${canTranscribe.get()}}"""
                    )
                    path.endsWith("/transcriptions/reserve") -> {
                        if (reserveStatus.get() != 200) {
                            jsonErr(reserveStatus.get(), """{"code":"INSUFFICIENT_CREDIT","message":"اعتبار ناکافی"}"""
                            )
                        } else {
                            jsonOk(
                                """{"job_uuid":"11111111-2222-3333-4444-555555555555","status":"reserved",
                                   "minutes_cost":11,"source":"gift",
                                   "applied":{"gift_units":1,"subscription_minutes":0,"purchased_minutes":0},
                                   "reservation_expires_in":1800}"""
                            )
                        }
                    }
                    path.endsWith("/transcriptions/complete") -> {
                        completeCallCount.incrementAndGet()
                        if (completeStatus.get() != 200) {
                            jsonErr(503, """{"code":"SERVER_ERROR","message":"خطای داخلی"}"""
                            )
                        } else {
                            jsonOk(
                                """{"job_uuid":"11111111-2222-3333-4444-555555555555","status":"completed","minutes_cost":11,"completed_at":"2026-12-31 20:00:00"}"""
                            )
                        }
                    }
                    path.endsWith("/transcriptions/fail") -> {
                        if (failStatus.get() != 200) {
                            jsonErr(503, """{"code":"SERVER_ERROR","message":"خطای داخلی"}"""
                            )
                        } else {
                            jsonOk(
                                """{"job_uuid":"11111111-2222-3333-4444-555555555555","status":"failed","refunded":{"gift_units":1,"subscription_minutes":0,"purchased_minutes":0}}"""
                            )
                        }
                    }
                    path.endsWith("/offline/lease") -> jsonOk(
                        """{"lease_uuid":"0b5141e8-4395-4993-9a45-3b8b8d161c10","payload":${jsonString(realLeasePayload)},
                           "signature":"$realLeaseSignature","public_key":"$realLeasePublicKey",
                           "algorithm":"Ed25519","quota_minutes":120,
                           "issued_at":"2026-12-31 20:07:09","expires_at":"2099-01-07 20:07:09"}"""
                    )
                    path.endsWith("/offline/sync") -> jsonOk(
                        """{"lease_uuid":"l1","accepted_events":1,"rejected_events":[],
                           "consumed_minutes":2,"lease_consumed_minutes":6,"quota_minutes":120}"""
                    )
                    path.endsWith("/auth/refresh") -> jsonOk(
                        """{"token":"fresh-token-2","expires_at":"2099-01-01 00:00:00"}"""
                    )
                    else -> jsonErr(404, """{"code":"NOT_FOUND","message":"nf"}"""
                    )
                }.setHeader("Content-Type", "application/json")
            }
        }
        server.start()
        files = tmp.newFolder()
        apiConfig = ApiConfig(files)
        runBlocking { apiConfig.setBaseUrl(server.url("/").toString().trimEnd('/')) }
        session = SessionManager(files)
        pendingJobs = PendingJobsStore(files)
        offlineStore = OfflineLeaseStore(files)
        val client = ApiClient(session, apiConfig)
        val api = ApiService(client)
        val deviceIds = DeviceIdProvider(files)
        billing = TranscriptionBillingManager(
            session = session,
            usage = ApiUsageRepository(api),
            account = ApiAccountRepository(api),
            offline = ApiOfflineRepository(api),
            pendingJobs = pendingJobs,
            leaseStore = offlineStore
        )
        runBlocking {
            session.initSession()
            pendingJobs.load()
            offlineStore.load()
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonString(value: String): String {
        // escape ساده برای قرار دادن payload در JSON Mock
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    private fun login() = runBlocking { session.save("tok-1", Long.MAX_VALUE, 7, "09300000000") }

    @Test
    fun `no session gates to NEED_LOGIN`() = runBlocking {
        val decision = billing.gate("rec-1", 620, "recording")
        assertTrue(decision is GateDecision.NeedLogin)
    }

    @Test
    fun `online reserve succeeds and job is persisted`() = runBlocking {
        login()
        val decision = billing.gate("rec-1", 620, "recording")
        assertTrue(decision is GateDecision.RunOnline)
        val job = pendingJobs.byRecording("rec-1")
        assertNotNull(job)
        assertEquals(PendingJob.RESERVED, job!!.state)
        assertEquals(11, job.minutesCost)
        // هدر Idempotency با کلید مشتق از job_uuid ارسال شده (همان کلیدِ persist‌شده)
        val reserveKey = seenIdemKeys.get().last { it.first == "reserve" }.second
        assertEquals("reserve:${job.jobUuid}", reserveKey)
    }

    @Test
    fun `insufficient credit gates to NEED_CREDIT`() = runBlocking {
        login()
        canTranscribe.set(true)
        reserveStatus.set(402)
        val decision = billing.gate("rec-2", 600, "file")
        assertTrue(decision is GateDecision.NeedCredit)
        assertEquals(null, pendingJobs.byRecording("rec-2"))
    }

    @Test
    fun `offline with valid signed lease records a queued event`() = runBlocking {
        login()
        // امضای fixture واقعی — تأیید سمت اپ
        assertTrue(OfflineLeaseVerifier.verify(realLeasePayload, realLeaseSignature, realLeasePublicKey))
        val saved = offlineStore.saveLease(
            com.ava.studio.data.remote.dto.LeaseResponse(
                leaseUuid = "0b5141e8-4395-4993-9a45-3b8b8d161c10",
                payload = realLeasePayload,
                signature = realLeaseSignature,
                publicKey = realLeasePublicKey,
                algorithm = "Ed25519",
                quotaMinutes = 120,
                issuedAt = "2026-12-31 20:07:09",
                expiresAt = "2099-01-07 20:07:09"
            )
        )
        assertTrue(saved)
        // سرور از دسترس خارج می‌شود
        server.shutdown()
        val decision = billing.gate("rec-3", 300, "recording")
        assertTrue(decision is GateDecision.RunOffline)
        val s = offlineStore.current()
        assertEquals(1, s.events.size)
        assertEquals(300L, s.queuedSeconds)
    }

    @Test
    fun `offline quota cap blocks event beyond signed quota`() = runBlocking {
        login()
        // سقف از payload امضاشده می‌آید (۱۲۰ دقیقه) — نه فیلد نمایشی پاکت
        offlineStore.saveLease(
            com.ava.studio.data.remote.dto.LeaseResponse(
                leaseUuid = "l2", payload = realLeasePayload, signature = realLeaseSignature,
                publicKey = realLeasePublicKey, algorithm = "Ed25519", quotaMinutes = 999,
                issuedAt = "2026-12-31 20:07:09", expiresAt = "2099-01-07 20:07:09"
            )
        )
        assertEquals(120, offlineStore.current().payloadQuotaMinutes)
        server.shutdown()
        // ۱۲۱ دقیقه > سقف امضاشدهٔ ۱۲۰ دقیقه → رد؛ حتی اگر پاکت دروغ بگوید ۹۹۹
        val first = billing.gate("rec-4a", 7300, "file")
        assertTrue(first is GateDecision.OfflineBlocked)
    }

    @Test
    fun `completed job is finalized idempotently`() = runBlocking {
        login()
        val decision = billing.gate("rec-5", 620, "file") as GateDecision.RunOnline
        billing.markResultSaved(decision.jobUuid, "transcript-1")
        billing.finish(decision.jobUuid, BillingOutcome.Completed, "transcript-1")
        assertEquals(null, pendingJobs.byUuid(decision.jobUuid))
        val key = seenIdemKeys.get().last { it.first == "complete" }.second
        assertEquals("complete:${decision.jobUuid}", key)
    }

    @Test
    fun `network loss during complete goes to pending queue and recovers`() = runBlocking {
        login()
        val decision = billing.gate("rec-6", 620, "file") as GateDecision.RunOnline
        // خطای سرور (503) → complete ناموفق → COMPLETE_PENDING
        completeStatus.set(503)
        billing.finish(decision.jobUuid, BillingOutcome.Completed, "transcript-6")
        val pending = pendingJobs.byUuid(decision.jobUuid)
        assertEquals(PendingJob.COMPLETE_PENDING, pending!!.state)
        assertTrue(pending.resultSaved)
        // بازیابی (UsageSyncWorker همان recoverPending را صدا می‌زند) — با همان کلید idempotent
        completeStatus.set(200)
        val keyBefore = seenIdemKeys.get().count { it.first == "complete" }
        billing.recoverPending()
        // finalize موفق → job از صف حذف می‌شود (نه حالت DONE)
        assertEquals(null, pendingJobs.byUuid(decision.jobUuid))
        // کلید هر دو تلاش یکسان است → سرور کسر را دو بار اعمال نمی‌کند
        val keys = seenIdemKeys.get().filter { it.first == "complete" }.map { it.second }.distinct()
        assertEquals(1, keys.size)
        assertTrue(seenIdemKeys.get().count { it.first == "complete" } > keyBefore)
    }

    @Test
    fun `failed job refunds and removes`() = runBlocking {
        login()
        val decision = billing.gate("rec-7", 620, "file") as GateDecision.RunOnline
        billing.finish(decision.jobUuid, BillingOutcome.Failed("user_cancelled"), "transcript-7")
        assertEquals(null, pendingJobs.byUuid(decision.jobUuid))
        val key = seenIdemKeys.get().last { it.first == "fail" }.second
        assertEquals("fail:${decision.jobUuid}", key)
    }

    @Test
    fun `crash recovery - reserved without saved result fails with refund`() = runBlocking {
        login()
        val decision = billing.gate("rec-8", 620, "file") as GateDecision.RunOnline
        // (کرش: هیچ markResultSaved نشده)
        billing.recoverPending()
        assertEquals(null, pendingJobs.byUuid(decision.jobUuid))
        assertTrue(seenIdemKeys.get().any { it.first == "fail" })
    }

    @Test
    fun `offline sync sends batch and clears accepted events`() = runBlocking {
        login()
        offlineStore.saveLease(
            com.ava.studio.data.remote.dto.LeaseResponse(
                leaseUuid = "0b5141e8-4395-4993-9a45-3b8b8d161c10", payload = realLeasePayload,
                signature = realLeaseSignature, publicKey = realLeasePublicKey, algorithm = "Ed25519",
                quotaMinutes = 120, issuedAt = "2026-12-31 20:07:09", expiresAt = "2099-01-07 20:07:09"
            )
        )
        offlineStore.enqueueEvent(
            OfflineEvent("e-1", "j-1", 120, "2026-12-31 21:00:00", "recording")
        )
        val (accepted, rejected) = billing.syncOfflineEvents()
        assertEquals(1, accepted)
        assertEquals(0, rejected)
        assertEquals(0, offlineStore.current().events.size)
    }
}
