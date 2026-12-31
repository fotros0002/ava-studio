package com.ava.studio

import com.ava.studio.core.device.DeviceIdProvider
import com.ava.studio.core.network.ApiClient
import com.ava.studio.core.network.ApiConfig
import com.ava.studio.core.network.ApiOutcome
import com.ava.studio.core.security.SessionManager
import com.ava.studio.data.billing.BillingOutcome
import com.ava.studio.data.billing.GateDecision
import com.ava.studio.data.billing.TranscriptionBillingManager
import com.ava.studio.data.local.OfflineEvent
import com.ava.studio.data.local.OfflineLeaseStore
import com.ava.studio.data.local.PendingJobsStore
import com.ava.studio.data.remote.ApiService
import com.ava.studio.data.remote.dto.DeviceInfoDto
import com.ava.studio.data.remote.dto.OtpVerifyRequest
import com.ava.studio.data.repository.ApiAccountRepository
import com.ava.studio.data.repository.ApiAuthRepository
import com.ava.studio.data.repository.ApiOfflineRepository
import com.ava.studio.data.repository.ApiPaymentRepository
import com.ava.studio.data.repository.ApiUsageRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * **E2E واقعی HTTP** — کد کلاینت اپ (ApiClient/ApiService/repositories/billing)
 * در برابر سرور لایسنس واقعی در حال اجرا (مأموریت §12/§14/§15).
 *
 * آدرس سرور از متغیر محیطی AVA_SERVER می‌آید و پیش‌فرض `http://127.0.0.1:8080`
 * است (همان deployment واقعی sandbox). اگر سرور در دسترس نباشد، تست‌ها با
 * `Assume` پرش می‌شوند تا در CI بدون سرور سبز بمانند.
 *
 * سناریوهای مأموریت پوشش‌داده‌شده:
 *  ۱) ثبت‌نام/ورود OTP  ۲) خواندن مالی  ۳) تبدیل موفق  ۴) تبدیل ناموفق+بازگشت
 *  ۵) قطع/بازیابی + Idempotent replay  ۶) مجوز آفلاین  ۷) مدیریت دستگاه
 *  ۸) مدیریت نشست (refresh/logout)  ۹) پرداخت Mock
 */
class AvaServerHttpE2ETest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val serverBase: String =
        System.getenv("AVA_SERVER") ?: "http://127.0.0.1:8080"

    private lateinit var apiConfig: ApiConfig
    private lateinit var session: SessionManager
    private lateinit var billing: TranscriptionBillingManager
    private lateinit var pendingJobs: PendingJobsStore
    private lateinit var offlineStore: OfflineLeaseStore
    private lateinit var auth: ApiAuthRepository
    private lateinit var account: ApiAccountRepository
    private lateinit var usage: ApiUsageRepository
    private lateinit var payment: ApiPaymentRepository
    private lateinit var deviceIds: DeviceIdProvider

    private fun serverUp(): Boolean = runCatching {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(2, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val req = okhttp3.Request.Builder().url("$serverBase/api/v1/plans").build()
        client.newCall(req).execute().use { it.code == 200 }
    }.getOrDefault(false)

    @Before
    fun setUp() {
        Assume.assumeTrue("سرور واقعی در $serverBase در دسترس نیست — تست E2E پرش می‌شود", serverUp())
        val files = tmp.newFolder()
        apiConfig = ApiConfig(files)
        runBlocking { apiConfig.setBaseUrl(serverBase) }
        session = SessionManager(files)
        pendingJobs = PendingJobsStore(files)
        offlineStore = OfflineLeaseStore(files)
        val client = ApiClient(session, apiConfig)
        val api = ApiService(client)
        deviceIds = DeviceIdProvider(files)
        auth = ApiAuthRepository(api, session, deviceIds)
        account = ApiAccountRepository(api)
        usage = ApiUsageRepository(api)
        payment = ApiPaymentRepository(api)
        billing = TranscriptionBillingManager(
            session = session,
            usage = usage,
            account = account,
            offline = ApiOfflineRepository(api),
            pendingJobs = pendingJobs,
            leaseStore = offlineStore
        )
        runBlocking { session.initSession() }
    }

    /** سناریو ۱: ثبت‌نام/ورود — OTP با درایور fake سرور (کد از لاگ dev خوانده می‌شود) */
    private suspend fun loginNewUser(): Triple<Int, String, Boolean> {
        val phone = "093" + (10000000..99999999).random()
        val challenge = auth.requestOtp(phone)
        assertTrue(challenge is ApiOutcome.Success)
        val c = (challenge as ApiOutcome.Success).data
        val code = readFakeOtp(phone)
        assertNotNull("کد OTP از storage/logs/dev-otp.log خوانده نشد", code)
        val verify = auth.verifyOtp(phone, c.challengeId, code!!)
        assertTrue("verify ناموفق: ${verify}", verify is ApiOutcome.Success)
        val data = (verify as ApiOutcome.Success).data
        assertTrue(data.token.isNotBlank())
        return Triple(data.user.id, data.token, data.freeGrant?.unitsRemaining == 5)
    }

    private fun readFakeOtp(phone: String): String? {
        val log = java.io.File("/home/z/my-project/work/ava-license/storage/logs/dev-otp.log")
        if (!log.isFile) return null
        return log.readLines().lastOrNull { it.contains("$phone =>") }
            ?.substringAfter("=>")?.trim()
    }

    @Test
    fun `scenario 1+2 - register login then read financial views`() = runBlocking {
        val (userId, token, hasGift) = loginNewUser()
        assertTrue(hasGift)
        val me = account.me()
        assertTrue(me is ApiOutcome.Success)
        assertEquals(userId, (me as ApiOutcome.Success).data.id)
        val wallet = account.wallet()
        assertTrue(wallet is ApiOutcome.Success)
        assertEquals(5, (wallet as ApiOutcome.Success).data.gift?.unitsRemaining)
        val license = account.license()
        assertTrue((license as ApiOutcome.Success).data.valid)
    }

    @Test
    fun `scenario 3 - successful conversion consumes one gift unit`() = runBlocking {
        val (_, _, _) = loginNewUser()
        val decision = billing.gate("e2e-rec-1", 620, "recording")
        assertTrue(decision is GateDecision.RunOnline)
        val job = (decision as GateDecision.RunOnline).jobUuid
        assertEquals(11, decision.minutesCost)
        billing.markResultSaved(job, "t-1")
        billing.finish(job, BillingOutcome.Completed, "t-1")
        // پس از finish: job پاک شده و کیف یک واحد کم شده
        val wallet = (account.wallet() as ApiOutcome.Success).data
        assertEquals(4, wallet.gift?.unitsRemaining)
    }

    @Test
    fun `scenario 4 - failed conversion refunds completely`() = runBlocking {
        loginNewUser()
        val decision = billing.gate("e2e-rec-2", 1800, "file")
        assertTrue(decision is GateDecision.RunOnline)
        val job = (decision as GateDecision.RunOnline).jobUuid
        billing.finish(job, BillingOutcome.Failed("user_cancelled"), null)
        val wallet = (account.wallet() as ApiOutcome.Success).data
        assertEquals(5, wallet.gift?.unitsRemaining)
    }

    @Test
    fun `scenario 5 - idempotent reserve replay does not double-charge`() = runBlocking {
        loginNewUser()
        val jobUuid = ApiService.newUuid()
        val first = usage.reserve(jobUuid, 600, "file")
        assertTrue(first is ApiOutcome.Success)
        val walletBefore = (account.wallet() as ApiOutcome.Success).data
        val replay = usage.reserve(jobUuid, 600, "file")
        assertTrue(replay is ApiOutcome.Success)
        val walletAfter = (account.wallet() as ApiOutcome.Success).data
        assertEquals(walletBefore.gift?.unitsRemaining, walletAfter.gift?.unitsRemaining)
        // نهایی‌سازی تا رزرو باز بماند
        usage.fail(jobUuid, "cleanup")
        Unit
    }

    @Test
    fun `scenario 6 - offline lease is issued, verified and synced`() = runBlocking {
        loginNewUser()
        assertTrue(billing.renewLease())
        val s = offlineStore.current()
        assertNotNull(s.lease)
        assertTrue(s.signatureVerified)
        assertTrue(s.payloadQuotaMinutes > 0)
        // یک رویداد آفلاین ثبت و همگام شود
        val event = OfflineEvent(
            eventUuid = ApiService.newUuid(),
            jobUuid = ApiService.newUuid(),
            durationSeconds = 120,
            occurredAt = java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Tehran"))
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
            sourceType = "recording"
        )
        assertTrue(offlineStore.enqueueEvent(event))
        val (accepted, rejected) = billing.syncOfflineEvents()
        assertTrue("sync accepted=$accepted rejected=$rejected", accepted >= 1 && rejected == 0)
    }

    @Test
    fun `scenario 7 - device register idempotent and devices listed`() = runBlocking {
        loginNewUser()
        val uuid = deviceIds.deviceId()
        val api = ApiService(ApiClient(session, apiConfig))
        val request = com.ava.studio.data.remote.dto.DeviceRegisterRequest(
            DeviceInfoDto(uuid, "E2E", "Android 14", "1.3.0"), true
        )
        // ثبت با همان کلید idempotent مشتق از uuid — دو بار
        val res1 = api.registerDevice(request, "register:$uuid")
        assertTrue(res1 is ApiOutcome.Success)
        val res2 = api.registerDevice(request, "register:$uuid")
        assertTrue(res2 is ApiOutcome.Success)
        val devices = account.devices()
        assertTrue((devices as ApiOutcome.Success).data.isNotEmpty())
    }

    @Test
    fun `scenario 8 - session refresh rotates token and logout revokes`() = runBlocking {
        val (_, oldToken, _) = loginNewUser()
        val api = ApiService(ApiClient(session, apiConfig))
        val refresh = api.refresh()
        assertTrue(refresh is ApiOutcome.Success)
        val newToken = (refresh as ApiOutcome.Success).data.token
        assertTrue(newToken != oldToken)
        // توکن قبلی ابطال شده → با OkHttp خام و توکن قدیمی: 401
        val oldTokenProbe = rawGet("$serverBase/api/v1/me", oldToken)
        assertTrue(oldTokenProbe.first == 401)
        // logout با توکن جدید (توکن جدید را دستی در session ست می‌کنیم —
        // فراخوانی خام refresh سمت اپ از مسیر ApiClient همین کار را می‌کند)
        val loggedIn = session.state.value as com.ava.studio.core.security.SessionState.LoggedIn
        session.save(newToken, Long.MAX_VALUE, loggedIn.userId, loggedIn.phone)
        val logout = api.logout()
        assertTrue(logout is ApiOutcome.Success)
        val afterLogout = api.me()
        assertTrue(afterLogout is ApiOutcome.Failure)
    }

    @Test
    fun `scenario 9 - mock bazaar payment credits wallet once`() = runBlocking {
        loginNewUser()
        val idem = "order:" + ApiService.newUuid()
        val order = payment.createOrder("credit_300", idem)
        assertTrue(order is ApiOutcome.Success)
        val orderNo = (order as ApiOutcome.Success).data.orderNo
        val purchaseToken = "e2e-mock-" + ApiService.newUuid()
        val verify = payment.verifyBazaar(
            orderNo = orderNo,
            sku = (order.data.product?.sku) ?: "ava_credit_300",
            purchaseToken = purchaseToken,
            packageName = "ir.ava.studio",
            idempotencyKey = "verify:$purchaseToken"
        )
        assertTrue(verify is ApiOutcome.Success)
        assertTrue((verify as ApiOutcome.Success).data.credited)
        val wallet = (account.wallet() as ApiOutcome.Success).data
        assertEquals(300, wallet.purchased?.minutes)
    }

    /** GET خام با توکن مشخص — فقط برای تست ابطال توکن (نتیجه = http code). */
    private fun rawGet(url: String, token: String): Pair<Int, String> = runCatching {
        val req = okhttp3.Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        okhttp3.OkHttpClient().newCall(req).execute().use { res ->
            res.code to res.body?.string().orEmpty()
        }
    }.getOrDefault(-1 to "")
}
