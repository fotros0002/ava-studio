package com.ava.studio.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DTOهای قرارداد API — نام فیلدها عیناً مطابق سرور (snake_case).
 * مرجع: docs/integration/API_CONTRACT.md — این فایل نباید از قرارداد منحرف شود.
 */

// ───────────────────────────── Auth ─────────────────────────────

@Serializable
data class OtpRequestRequest(val phone: String)

@Serializable
data class OtpChallengeDto(
    @SerialName("challenge_id") val challengeId: Int,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("resend_after") val resendAfter: Int
)

@Serializable
data class DeviceInfoDto(
    val uuid: String,
    val name: String,
    val os: String,
    @SerialName("app_version") val appVersion: String
)

@Serializable
data class OtpVerifyRequest(
    val phone: String,
    @SerialName("challenge_id") val challengeId: Int,
    val code: String,
    val device: DeviceInfoDto
)

@Serializable
data class UserDto(
    val id: Int,
    val phone: String,
    val status: String,
    @SerialName("registered_at") val registeredAt: String? = null,
    @SerialName("last_login_at") val lastLoginAt: String? = null
)

@Serializable
data class DeviceDto(
    val id: Int,
    val uuid: String,
    val name: String? = null,
    @SerialName("os_version") val osVersion: String? = null,
    @SerialName("app_version") val appVersion: String? = null,
    val status: String? = null,
    @SerialName("is_current") val isCurrent: Boolean? = null,
    @SerialName("activated_at") val activatedAt: String? = null,
    @SerialName("deactivated_at") val deactivatedAt: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null
)

@Serializable
data class FreeGrantDto(
    @SerialName("units_total") val unitsTotal: Int = 0,
    @SerialName("units_remaining") val unitsRemaining: Int = 0,
    @SerialName("expires_at") val expiresAt: String? = null,
    val status: String? = null
)

@Serializable
data class OtpVerifyResponse(
    val token: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("is_new_user") val isNewUser: Boolean = false,
    val user: UserDto,
    val device: DeviceDto? = null,
    @SerialName("device_activated") val deviceActivated: Boolean = true,
    @SerialName("device_message") val deviceMessage: String? = null,
    @SerialName("free_grant") val freeGrant: FreeGrantDto? = null
)

@Serializable
data class TokenDto(
    val token: String,
    @SerialName("expires_at") val expiresAt: String
)

@Serializable
data class LogoutDto(val revoked: Boolean)

@Serializable
data class MeResponse(
    val id: Int,
    val phone: String,
    val status: String,
    @SerialName("registered_at") val registeredAt: String? = null,
    @SerialName("last_login_at") val lastLoginAt: String? = null,
    val license: LicenseDto? = null,
    val wallet: WalletDto? = null,
    val subscription: SubscriptionDto? = null,
    @SerialName("free_grant") val freeGrant: FreeGrantDto? = null,
    val device: DeviceDto? = null
)

// ───────────────────────────── Device ─────────────────────────────

@Serializable
data class DeviceRegisterRequest(
    val device: DeviceInfoDto,
    val activate: Boolean = true
)

@Serializable
data class DeviceRegisterResponse(
    val device: DeviceDto,
    val activated: Boolean,
    val message: String? = null
)

@Serializable
data class DeviceDeactivateResponse(
    val deactivated: Boolean,
    val message: String? = null
)

// ───────────────────────────── License / Wallet ─────────────────────────────

@Serializable
data class LicenseDto(
    @SerialName("license_key") val licenseKey: String? = null,
    val status: String? = null,
    @SerialName("issued_at") val issuedAt: String? = null,
    @SerialName("last_validated_at") val lastValidatedAt: String? = null,
    val valid: Boolean = false
)

@Serializable
data class SubscriptionDto(
    val type: String? = null,
    @SerialName("plan_title") val planTitle: String? = null,
    val status: String? = null,
    @SerialName("period_start") val periodStart: String? = null,
    @SerialName("period_end") val periodEnd: String? = null,
    @SerialName("quota_minutes") val quotaMinutes: Int? = null,
    @SerialName("remaining_minutes") val remainingMinutes: Int? = null,
    @SerialName("canceled_at") val canceledAt: String? = null
)

@Serializable
data class WalletDto(
    val gift: FreeGrantDto? = null,
    val subscription: SubscriptionDto? = null,
    val purchased: PurchasedBucketDto? = null,
    val total: WalletTotalDto? = null
)

@Serializable
data class PurchasedBucketDto(
    val minutes: Int = 0,
    val reserved: Int = 0,
    val available: Int = 0,
    @SerialName("expires_at") val expiresAt: String? = null
)

@Serializable
data class WalletTotalDto(
    @SerialName("minutes_available") val minutesAvailable: Int = 0,
    @SerialName("free_conversions") val freeConversions: Int = 0
)

@Serializable
data class WalletTransactionDto(
    val id: Long,
    val direction: String,
    val bucket: String,
    val unit: String,
    val amount: Int,
    @SerialName("balance_after") val balanceAfter: Int = 0,
    @SerialName("txn_type") val txnType: String,
    @SerialName("source_type") val sourceType: String? = null,
    @SerialName("source_id") val sourceId: String? = null,
    val note: String? = null,
    @SerialName("created_at") val createdAt: String? = null
)

/**
 * صفحهٔ تراکنش‌ها — شکل واقعی سرور: envelope.data = آرایه ردیف‌ها و
 * page/per_page/total داخل envelope.meta (بررسی‌شده از Response::ok +
 * MeController::transactions). این کلاس سمت کلاینت ساخته می‌شود.
 */
data class TransactionPage(
    val rows: List<WalletTransactionDto> = emptyList(),
    val page: Int = 1,
    val perPage: Int = 20,
    val total: Int = 0
)

/** نمای کامل UI — سرور مرجع محاسبات؛ اپ فقط نمایش می‌دهد. */
@Serializable
data class EntitlementsResponse(
    val account: UserDto? = null,
    val license: LicenseDto? = null,
    val subscription: SubscriptionDto? = null,
    @SerialName("purchased_credit") val purchasedCredit: PurchasedBucketDto? = null,
    @SerialName("gift_credit") val giftCredit: FreeGrantDto? = null,
    val device: DeviceDto? = null,
    val offline: OfflineStatusDto? = null,
    @SerialName("can_transcribe") val canTranscribe: Boolean = false
)

@Serializable
data class PlanDto(
    val code: String,
    val title: String,
    @SerialName("quota_minutes") val quotaMinutes: Int = 0,
    @SerialName("period_days") val periodDays: Int = 0,
    @SerialName("price_irt") val priceIrt: Long = 0,
    val description: String? = null
)

@Serializable
data class ProductDto(
    val code: String,
    val title: String,
    val type: String? = null,
    val sku: String? = null,
    @SerialName("price_irt") val priceIrt: Long? = null
)

// ───────────────────────────── Usage ─────────────────────────────

@Serializable
data class ReserveRequest(
    @SerialName("job_uuid") val jobUuid: String,
    @SerialName("duration_seconds") val durationSeconds: Long,
    @SerialName("source_type") val sourceType: String
)

@Serializable
data class AppliedDto(
    @SerialName("gift_units") val giftUnits: Int = 0,
    @SerialName("subscription_minutes") val subscriptionMinutes: Int = 0,
    @SerialName("purchased_minutes") val purchasedMinutes: Int = 0
)

@Serializable
data class ReserveResponse(
    @SerialName("job_uuid") val jobUuid: String,
    val status: String,
    @SerialName("minutes_cost") val minutesCost: Int,
    val source: String,
    val applied: AppliedDto? = null,
    @SerialName("reservation_expires_in") val reservationExpiresIn: Int? = null
)

@Serializable
data class CompleteRequest(@SerialName("job_uuid") val jobUuid: String)

@Serializable
data class CompleteResponse(
    @SerialName("job_uuid") val jobUuid: String,
    val status: String,
    @SerialName("minutes_cost") val minutesCost: Int? = null,
    @SerialName("completed_at") val completedAt: String? = null
)

@Serializable
data class FailRequest(
    @SerialName("job_uuid") val jobUuid: String,
    val reason: String
)

@Serializable
data class RefundDto(
    @SerialName("gift_units") val giftUnits: Int = 0,
    @SerialName("subscription_minutes") val subscriptionMinutes: Int = 0,
    @SerialName("purchased_minutes") val purchasedMinutes: Int = 0
)

@Serializable
data class FailResponse(
    @SerialName("job_uuid") val jobUuid: String,
    val status: String,
    val refunded: RefundDto? = null
)

// ───────────────────────────── Payment ─────────────────────────────

@Serializable
data class CreateOrderRequest(@SerialName("product_code") val productCode: String)

@Serializable
data class OrderResponse(
    @SerialName("order_no") val orderNo: String,
    @SerialName("amount_irt") val amountIrt: Long = 0,
    val product: ProductDto? = null
)

@Serializable
data class BazaarVerifyRequest(
    @SerialName("order_no") val orderNo: String,
    val sku: String,
    @SerialName("purchase_token") val purchaseToken: String,
    @SerialName("package_name") val packageName: String,
    @SerialName("purchase_time") val purchaseTime: String? = null
)

@Serializable
data class BazaarVerifyResponse(
    @SerialName("order_no") val orderNo: String,
    val status: String,
    val credited: Boolean = false
)

// ───────────────────────────── Offline lease ─────────────────────────────

/** پاسخ lease — payload همان رشتهٔ کانونیکال امضاشده است و هرگز بازنویسی نمی‌شود. */
@Serializable
data class LeaseResponse(
    @SerialName("lease_uuid") val leaseUuid: String,
    val payload: String,
    val signature: String,
    @SerialName("public_key") val publicKey: String,
    val algorithm: String = "Ed25519",
    @SerialName("quota_minutes") val quotaMinutes: Int,
    @SerialName("issued_at") val issuedAt: String,
    @SerialName("expires_at") val expiresAt: String
)

@Serializable
data class SyncEventDto(
    @SerialName("event_uuid") val eventUuid: String,
    @SerialName("job_uuid") val jobUuid: String,
    @SerialName("duration_seconds") val durationSeconds: Long,
    @SerialName("occurred_at") val occurredAt: String,
    @SerialName("source_type") val sourceType: String
)

@Serializable
data class SyncRequest(
    @SerialName("lease_uuid") val leaseUuid: String,
    @SerialName("batch_uuid") val batchUuid: String,
    val events: List<SyncEventDto>
)

@Serializable
data class RejectedEventDto(
    @SerialName("event_uuid") val eventUuid: String,
    val error: String? = null,
    val message: String? = null
)

@Serializable
data class SyncResponse(
    @SerialName("lease_uuid") val leaseUuid: String,
    @SerialName("accepted_events") val acceptedEvents: Int = 0,
    @SerialName("rejected_events") val rejectedEvents: List<RejectedEventDto> = emptyList(),
    @SerialName("consumed_minutes") val consumedMinutes: Int? = null,
    @SerialName("lease_consumed_minutes") val leaseConsumedMinutes: Int? = null,
    @SerialName("quota_minutes") val quotaMinutes: Int? = null
)

@Serializable
data class OfflineStatusDto(
    @SerialName("lease_uuid") val leaseUuid: String? = null,
    val status: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("quota_minutes") val quotaMinutes: Int? = null,
    @SerialName("consumed_minutes") val consumedMinutes: Int? = null,
    @SerialName("last_sync_at") val lastSyncAt: String? = null
)
