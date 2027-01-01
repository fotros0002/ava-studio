package com.ava.studio.data.repository

import com.ava.studio.core.device.DeviceIdProvider
import com.ava.studio.core.network.ApiOutcome
import com.ava.studio.core.security.SessionManager
import com.ava.studio.data.remote.ApiService
import com.ava.studio.data.remote.dto.*
import javax.inject.Inject
import javax.inject.Singleton
/**
 * Repositoryهای حساب/پرداخت/آفلاین روی [ApiService].
 * همه فقط [ApiOutcome] برمی‌گردانند؛ هیچ exceptionی از مرز لایه عبور نمی‌کند.
 */

@Singleton
class ApiAuthRepository @Inject constructor(
    private val api: ApiService,
    private val session: SessionManager,
    private val deviceIds: DeviceIdProvider
) {
    suspend fun requestOtp(phone: String): ApiOutcome<OtpChallengeDto> =
        api.requestOtp(phone)

    /**
     * verify + ذخیرهٔ نشست + ثبت دستگاه (قرارداد AUTH_FLOW + DEVICE_FLOW).
     * پاسخ `device_activated=false` یعنی دستگاه دوم ثبت ولی غیرفعال شد؛
     * نشست در هر دو حالت ذخیره می‌شود تا UI مسیر تعویض دستگاه را نشان دهد.
     */
    suspend fun verifyOtp(phone: String, challengeId: Int, code: String): ApiOutcome<OtpVerifyResponse> {
        val device = DeviceInfoDto(
            uuid = deviceIds.deviceId(),
            name = deviceIds.displayName(),
            os = deviceIds.osLabel(),
            appVersion = AppMeta.versionName
        )
        val result = api.verifyOtp(OtpVerifyRequest(phone, challengeId, code, device))
        if (result is ApiOutcome.Success) {
            session.save(
                token = result.data.token,
                expiresAtMs = com.ava.studio.core.network.ServerTime.toEpochMs(result.data.expiresAt),
                userId = result.data.user.id,
                phone = result.data.user.phone
            )
        }
        return result
    }

    suspend fun logout(): ApiOutcome<LogoutDto> {
        val result = api.logout()
        // خروج محلی همیشه انجام می‌شود حتی اگر تماس شبکه شکست بخورد
        session.clear()
        return result
    }

    suspend fun deactivateDevice(): ApiOutcome<DeviceDeactivateResponse> {
        val result = api.deactivateDevice("deactivate:${deviceIds.deviceId()}")
        if (result is ApiOutcome.Success && result.data.deactivated) {
            // توکن‌های دستگاه (شامل جاری) ابطال شده‌اند
            session.clear()
        }
        return result
    }
}

@Singleton
class ApiAccountRepository @Inject constructor(
    private val api: ApiService
) {
    suspend fun me(): ApiOutcome<MeResponse> = api.me()
    suspend fun license(): ApiOutcome<LicenseDto> = api.license()
    suspend fun entitlements(): ApiOutcome<EntitlementsResponse> = api.entitlements()
    suspend fun wallet(): ApiOutcome<WalletDto> = api.wallet()

    /** صفحه‌بندی از envelope.meta — شکل واقعی سرور (data = آرایه ردیف‌ها). */
    suspend fun transactions(page: Int, perPage: Int): ApiOutcome<TransactionPage> {
        val res = api.transactions(page, perPage)
        if (res !is ApiOutcome.Success) return ApiOutcome.NoNetwork(IllegalStateException("unreachable"))
        val meta = res.meta
        val built = TransactionPage(
            rows = res.data,
            page = (meta?.get("page") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: page,
            perPage = (meta?.get("per_page") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: perPage,
            total = (meta?.get("total") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: res.data.size
        )
        return ApiOutcome.Success(built, res.requestId, res.replay, res.meta)
    }

    suspend fun plans(): ApiOutcome<List<PlanDto>> = api.plans()
    suspend fun products(): ApiOutcome<List<ProductDto>> = api.products()
    suspend fun currentSubscription(): ApiOutcome<SubscriptionDto?> = api.currentSubscription()
    suspend fun devices(): ApiOutcome<List<DeviceDto>> = api.devices()
    suspend fun currentDevice(): ApiOutcome<DeviceDto?> = api.currentDevice()
}

@Singleton
class ApiUsageRepository @Inject constructor(
    private val api: ApiService
) {
    suspend fun reserve(jobUuid: String, durationSeconds: Long, sourceType: String): ApiOutcome<ReserveResponse> =
        api.reserve(ReserveRequest(jobUuid, durationSeconds, sourceType), idempotencyKey = "reserve:$jobUuid")

    suspend fun complete(jobUuid: String): ApiOutcome<CompleteResponse> = api.complete(jobUuid)

    suspend fun fail(jobUuid: String, reason: String): ApiOutcome<FailResponse> = api.fail(jobUuid, reason)
}

@Singleton
class ApiPaymentRepository @Inject constructor(
    private val api: ApiService
) {
    suspend fun createOrder(productCode: String, idempotencyKey: String): ApiOutcome<OrderResponse> =
        api.createOrder(productCode, idempotencyKey)

    /**
     * تأیید رسید کافه‌بازار — فقط پاسخ رسمی سمت سرور ملاک اعطاست؛ اپ هرگز
     * اعتبار را از پاسخ SDK تخمین نمی‌زند (ضد اعطای دوباره: سرور + Idempotency).
     */
    suspend fun verifyBazaar(
        orderNo: String,
        sku: String,
        purchaseToken: String,
        packageName: String,
        purchaseTime: String? = null,
        idempotencyKey: String
    ): ApiOutcome<BazaarVerifyResponse> =
        api.bazaarVerify(
            BazaarVerifyRequest(orderNo, sku, purchaseToken, packageName, purchaseTime),
            idempotencyKey
        )

    suspend fun orders(): ApiOutcome<List<OrderResponse>> = api.orders()

    suspend fun paymentsHistory(page: Int, perPage: Int): ApiOutcome<TransactionPage> {
        val res = api.paymentsHistory(page, perPage)
        if (res !is ApiOutcome.Success) return ApiOutcome.NoNetwork(IllegalStateException("unreachable"))
        val meta = res.meta
        val built = TransactionPage(
            rows = res.data,
            page = (meta?.get("page") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: page,
            perPage = (meta?.get("per_page") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: perPage,
            total = (meta?.get("total") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: res.data.size
        )
        return ApiOutcome.Success(built, res.requestId, res.replay, res.meta)
    }
}

@Singleton
class ApiOfflineRepository @Inject constructor(
    private val api: ApiService
) {
    suspend fun requestLease(): ApiOutcome<LeaseResponse> =
        api.requestLease("lease:${com.ava.studio.data.remote.ApiService.newUuid()}")

    suspend fun sync(request: SyncRequest, idempotencyKey: String): ApiOutcome<SyncResponse> =
        api.syncBatch(request, idempotencyKey)

    suspend fun offlineStatus(): ApiOutcome<OfflineStatusDto> = api.offlineStatus()
}

/** متادیتای اپ — به سرور فقط برای نمایش دستگاه ارسال می‌شود. */
object AppMeta {
    val versionName: String = runCatching {
        com.ava.studio.BuildConfig.VERSION_NAME
    }.getOrDefault("dev")
}
