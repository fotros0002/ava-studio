package com.ava.studio.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * پاکت استاندارد پاسخ سرور لایسنس — قرارداد: docs/integration/API_CONTRACT.md §1
 * { "success": bool, "data": …|null, "error": {"code","message","details"}|null, "meta": {"request_id"} }
 * اپ این قرارداد را تغییر نمی‌دهد؛ سرور مرجع است.
 */
data class ApiError(
    val http: Int,
    val code: String?,
    val message: String,
    val requestId: String?
) {
    val isInsufficientCredit: Boolean get() = code == "INSUFFICIENT_CREDIT"
    val isDeviceNotActive: Boolean get() = code == "DEVICE_NOT_ACTIVE"
    val isBlocked: Boolean get() = code == "ACCOUNT_BLOCKED" || code == "FORBIDDEN"
}

/** نتیجه هر فراخوانی — عملیات مالی بدون تأیید سرور هرگز Success نمی‌شود. */
sealed interface ApiOutcome<out T> {
    data class Success<T>(
        val data: T,
        val requestId: String?,
        val replay: Boolean,
        /** meta کامل پاکت (برای endpointهای صفحه‌بندی‌شده مثل transactions). */
        val meta: JsonObject? = null
    ) : ApiOutcome<T>
    data class Failure(val error: ApiError) : ApiOutcome<Nothing>
    /** عدم اتصال/خطای IO — مصرف‌کننده باید به صف محلی/WorkManager برود. */
    data class NoNetwork(val cause: Exception) : ApiOutcome<Nothing>
    data class BadResponse(val message: String, val requestId: String?) : ApiOutcome<Nothing>
}

/** JSON مشترک برای همه DTOها: فیلد اضافهٔ سرور نادیده، null ارسال نمی‌شود. */
val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

@PublishedApi
internal data class EnvelopeMeta(val requestId: String?, val root: JsonObject)

@PublishedApi
internal fun extractEnvelope(text: String): Triple<Boolean, JsonElement?, EnvelopeMeta?> {
    val root = runCatching { ApiJson.parseToJsonElement(text).jsonObject }.getOrNull()
        ?: return Triple(false, null, null)
    val success = root["success"]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() } ?: false
    val meta = root["meta"]?.let { runCatching { it.jsonObject }.getOrNull() }
    val requestId = meta?.get("request_id")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    return Triple(success, root["data"], EnvelopeMeta(requestId, root))
}

@PublishedApi
internal fun errorFromEnvelope(http: Int, meta: EnvelopeMeta?): ApiError? {
    if (meta == null) return null
    val errorObj = meta.root["error"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: return null
    val code = errorObj["code"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
    val message = errorObj["message"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        ?: "خطای سرور"
    return ApiError(http = http, code = code, message = message, requestId = meta.requestId)
}
