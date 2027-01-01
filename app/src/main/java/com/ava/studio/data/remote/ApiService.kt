package com.ava.studio.data.remote

import com.ava.studio.core.network.ApiClient
import com.ava.studio.core.network.ApiOutcome
import com.ava.studio.data.remote.dto.*
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **تنها** سرویس API اپ — همهٔ endpointهای قرارداد /api/v1.
 * Clientهای پراکنده ممنوع؛ هر repository فقط این را صدا می‌زند.
 *
 * قواعد Idempotency (قرارداد §1):
 *  - reserve: کلید مشتق‌شده از job_uuid → تکرار همان پاسخ بدون کسر دوباره
 *  - complete/fail/orders/bazaar-verify/lease/sync/deactivate/register: کلید یکتا
 *    برای هر عملیات منطقی (derived از شناسهٔ عملیات، نه تصادفی per-call)
 */
@Singleton
class ApiService @Inject constructor(
    private val client: ApiClient
) {
    // ───────────── Auth ─────────────

    suspend fun requestOtp(phone: String): ApiOutcome<OtpChallengeDto> =
        client.call<OtpRequestRequest, OtpChallengeDto>(
            "POST", "/api/v1/auth/otp/request", OtpRequestRequest(phone), auth = false
        )

    suspend fun verifyOtp(request: OtpVerifyRequest): ApiOutcome<OtpVerifyResponse> =
        client.call<OtpVerifyRequest, OtpVerifyResponse>(
            "POST", "/api/v1/auth/otp/verify", request, auth = false
        )

    suspend fun refresh(): ApiOutcome<TokenDto> =
        client.call<TokenDto>("POST", "/api/v1/auth/refresh", allowRefresh = false)

    suspend fun logout(): ApiOutcome<LogoutDto> =
        client.call<LogoutDto>("POST", "/api/v1/auth/logout")

    suspend fun me(): ApiOutcome<MeResponse> = client.call<MeResponse>("GET", "/api/v1/me")

    // ───────────── Device ─────────────

    suspend fun registerDevice(request: DeviceRegisterRequest, idempotencyKey: String): ApiOutcome<DeviceRegisterResponse> =
        client.call<DeviceRegisterRequest, DeviceRegisterResponse>(
            "POST", "/api/v1/devices/register", request, idempotencyKey = idempotencyKey
        )

    suspend fun devices(): ApiOutcome<List<DeviceDto>> = client.call<List<DeviceDto>>("GET", "/api/v1/devices")

    suspend fun currentDevice(): ApiOutcome<DeviceDto?> = client.call<DeviceDto?>("GET", "/api/v1/devices/current")

    suspend fun deactivateDevice(idempotencyKey: String): ApiOutcome<DeviceDeactivateResponse> =
        client.call<DeviceDeactivateResponse>(
            "POST", "/api/v1/devices/deactivate", idempotencyKey = idempotencyKey
        )

    // ───────────── License / Wallet / Plans ─────────────

    suspend fun license(): ApiOutcome<LicenseDto> = client.call<LicenseDto>("GET", "/api/v1/license")

    suspend fun entitlements(): ApiOutcome<EntitlementsResponse> =
        client.call<EntitlementsResponse>("GET", "/api/v1/entitlements")

    suspend fun wallet(): ApiOutcome<WalletDto> = client.call<WalletDto>("GET", "/api/v1/wallet")

    suspend fun transactions(page: Int = 1, perPage: Int = 20): ApiOutcome<List<WalletTransactionDto>> =
        client.call<List<WalletTransactionDto>>("GET", "/api/v1/wallet/transactions?page=$page&per_page=$perPage")

    suspend fun plans(): ApiOutcome<List<PlanDto>> = client.call<List<PlanDto>>("GET", "/api/v1/plans", auth = false)

    suspend fun products(): ApiOutcome<List<ProductDto>> = client.call<List<ProductDto>>("GET", "/api/v1/products", auth = false)

    suspend fun currentSubscription(): ApiOutcome<SubscriptionDto?> =
        client.call<SubscriptionDto?>("GET", "/api/v1/subscriptions/current")

    // ───────────── Usage (بدون هیچ صوت/متنی) ─────────────

    suspend fun reserve(request: ReserveRequest, idempotencyKey: String): ApiOutcome<ReserveResponse> =
        client.call<ReserveRequest, ReserveResponse>(
            "POST", "/api/v1/transcriptions/reserve", request, idempotencyKey = idempotencyKey
        )

    suspend fun complete(jobUuid: String): ApiOutcome<CompleteResponse> =
        client.call<CompleteRequest, CompleteResponse>(
            "POST", "/api/v1/transcriptions/complete", CompleteRequest(jobUuid),
            idempotencyKey = "complete:$jobUuid"
        )

    suspend fun fail(jobUuid: String, reason: String): ApiOutcome<FailResponse> =
        client.call<FailRequest, FailResponse>(
            "POST", "/api/v1/transcriptions/fail", FailRequest(jobUuid, reason),
            idempotencyKey = "fail:$jobUuid"
        )

    // ───────────── Payment ─────────────

    suspend fun createOrder(productCode: String, idempotencyKey: String): ApiOutcome<OrderResponse> =
        client.call<CreateOrderRequest, OrderResponse>(
            "POST", "/api/v1/orders", CreateOrderRequest(productCode), idempotencyKey = idempotencyKey
        )

    suspend fun bazaarVerify(request: BazaarVerifyRequest, idempotencyKey: String): ApiOutcome<BazaarVerifyResponse> =
        client.call<BazaarVerifyRequest, BazaarVerifyResponse>(
            "POST", "/api/v1/payments/bazaar/verify", request, idempotencyKey = idempotencyKey
        )

    suspend fun orders(): ApiOutcome<List<OrderResponse>> = client.call<List<OrderResponse>>("GET", "/api/v1/orders")

    suspend fun paymentsHistory(page: Int = 1, perPage: Int = 20): ApiOutcome<List<WalletTransactionDto>> =
        client.call<List<WalletTransactionDto>>("GET", "/api/v1/payments/history?page=$page&per_page=$perPage")

    // ───────────── Offline lease ─────────────

    suspend fun requestLease(idempotencyKey: String): ApiOutcome<LeaseResponse> =
        client.call<LeaseResponse>("POST", "/api/v1/offline/lease", idempotencyKey = idempotencyKey)

    suspend fun syncBatch(request: SyncRequest, idempotencyKey: String): ApiOutcome<SyncResponse> =
        client.call<SyncRequest, SyncResponse>(
            "POST", "/api/v1/offline/sync", request, idempotencyKey = idempotencyKey
        )

    suspend fun offlineStatus(): ApiOutcome<OfflineStatusDto> =
        client.call<OfflineStatusDto>("GET", "/api/v1/offline/status")

    companion object {
        fun newUuid(): String = UUID.randomUUID().toString()
    }
}
