package com.ava.studio.core.network

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ava.studio.di.AvaFilesDir
import com.ava.studio.core.security.SessionManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * پیکربندی سرور — Base URL از Settings (DataStore) خوانده می‌شود.
 * پیش‌فرض بر اساس نوع بیلد (تفکیک سه محیط — مأموریت §6):
 *  - debug  → http://10.0.2.2:8080 (loopback میزبان در emulator؛ فقط در بیلد debug)
 *  - release → https://ava.alihoseinian.ir  (دامنه Production قطعی؛ API base = .../api/v1)
 * آدرس‌های توسعه (10.0.2.2/localhost) هرگز در APK نهایی Production وجود ندارند.
 */
@Singleton
class ApiConfig @Inject constructor(
    @AvaFilesDir filesDir: File
) {
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val key = stringPreferencesKey("base_url")
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = ioScope
    ) { File(filesDir, "ava_api.preferences_pb") }

    @Volatile
    var baseUrl: String = DEFAULT
        private set

    suspend fun load() {
        baseUrl = store.data.first()[key] ?: DEFAULT
    }

    suspend fun setBaseUrl(url: String) {
        val cleaned = url.trim().removeSuffix("/")
        store.edit { it[key] = cleaned }
        baseUrl = cleaned
    }

    companion object {
        /** مقدار پیش‌فرض بر اساس نوع بیلد از BuildConfig (بدون IP توسعه در release). */
        val DEFAULT: String = com.ava.studio.BuildConfig.DEFAULT_BASE_URL
    }
}

/**
 * **تنها** کلاینت HTTP اپ (قاعدهٔ مأموریت: ممنوعیت چند API Client پراکنده).
 *
 * مسئولیت‌ها:
 * - افزودن همهٔ هدرهای قرارداد: Accept/Content-Type JSON، Authorization Bearer،
 *   X-Idempotency-Key روی عملیات مالی
 * - روی 401: یک‌بار `POST /auth/refresh` → ذخیرهٔ توکن جدید → retry همان
 *   درخواست؛ در شکستِ refresh پاک‌سازی نشست (بدون حلقهٔ بی‌نهایت)
 * - جداسازی پاکت استاندارد پاسخ + نگاشت خطاهای قراردادی به [ApiError]
 * - عدم اتصال → [ApiOutcome.NoNetwork] (مبنای صف محلی/WorkManager)
 *
 * هیچ بایت صوتی/متنی هرگز از این کلاس عبور نمی‌کند.
 */
@Singleton
class ApiClient @Inject constructor(
    private val session: SessionManager,
    private val apiConfig: ApiConfig
) {
    @PublishedApi
    internal val json = ApiJson
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val refreshClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend inline fun <reified REQ, reified RES> call(
        method: String,
        path: String,
        body: REQ? = null,
        idempotencyKey: String? = null,
        auth: Boolean = true,
        allowRefresh: Boolean = true
    ): ApiOutcome<RES> = execute(
        method = method,
        path = path,
        bodyJson = body?.let { runCatching { json.encodeToJsonElement(it) }.getOrNull() as? JsonObject },
        idempotencyKey = idempotencyKey,
        auth = auth,
        deserializer = kotlinx.serialization.serializer<RES>(),
        allowRefresh = allowRefresh
    )

    suspend inline fun <reified RES> call(
        method: String,
        path: String,
        idempotencyKey: String? = null,
        auth: Boolean = true,
        allowRefresh: Boolean = true
    ): ApiOutcome<RES> = execute(
        method = method,
        path = path,
        bodyJson = null,
        idempotencyKey = idempotencyKey,
        auth = auth,
        deserializer = kotlinx.serialization.serializer<RES>(),
        allowRefresh = allowRefresh
    )

    @PublishedApi
    internal suspend fun <T> execute(
        method: String,
        path: String,
        bodyJson: JsonObject?,
        idempotencyKey: String?,
        auth: Boolean,
        deserializer: DeserializationStrategy<T>,
        allowRefresh: Boolean
    ): ApiOutcome<T> = withContext(Dispatchers.IO) {
        val ioResult = runCatching {
            var response = client.newCall(buildRequest(method, path, bodyJson, idempotencyKey, auth)).execute()
            if (allowRefresh && auth && response.code == 401) {
                val refreshed = refreshSession()
                if (refreshed) {
                    response.close()
                    response = client.newCall(buildRequest(method, path, bodyJson, idempotencyKey, auth)).execute()
                } else {
                    // توکن دیگر معتبر نیست — نشست پاک و پاسخ 401 اصلی برمی‌گردد
                    session.clear()
                }
            }
            response.use { res ->
                val requestId = res.header("X-Request-Id")
                val text = res.body?.string().orEmpty()
                val (success, dataEl, meta) = extractEnvelope(text)
                if (success) {
                    val replay = meta?.root?.get("meta")
                        ?.let { runCatching { it.jsonObject["replay"]?.jsonPrimitive?.booleanOrNull }.getOrNull() }
                        ?: false
                    val decoded = json.decodeFromJsonElement(deserializer, dataEl ?: JsonNull)
                    ApiOutcome.Success(
                        decoded,
                        meta?.requestId ?: requestId,
                        replay,
                        meta?.root?.get("meta")?.let { runCatching { it.jsonObject }.getOrNull() }
                    )
                } else {
                    val error = errorFromEnvelope(res.code, meta)
                        ?: ApiError(res.code, null, fallbackMessage(res.code), requestId)
                    ApiOutcome.Failure(error)
                }
            }
        }
        ioResult.fold(
            onSuccess = { it },
            onFailure = { e ->
                if (e is IOException) ApiOutcome.NoNetwork(e)
                else ApiOutcome.BadResponse(e.message ?: "پاسخ سرور قابل تفسیر نبود.", null)
            }
        )
    }

    private fun buildRequest(
        method: String,
        path: String,
        bodyJson: JsonObject?,
        idempotencyKey: String?,
        auth: Boolean
    ): Request {
        val url = apiConfig.baseUrl.trimEnd('/') + path
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
        if (auth) {
            session.tokenForRequest()?.let { builder.header("Authorization", "Bearer $it") }
        }
        idempotencyKey?.let { builder.header("X-Idempotency-Key", it) }
        when (method.uppercase()) {
            "GET" -> builder.get()
            "DELETE" -> if (bodyJson != null) builder.delete(bodyJson.toString().toRequestBody(jsonType)) else builder.delete()
            "PUT" -> builder.put((bodyJson?.toString() ?: "{}").toRequestBody(jsonType))
            else -> builder.post((bodyJson?.toString() ?: "{}").toRequestBody(jsonType))
        }
        return builder.build()
    }

    /** POST /auth/refresh — توکن فعلی ابطال و توکن جدید صادر می‌شود. */
    private suspend fun refreshSession(): Boolean {
        val token = session.tokenForRequest() ?: return false
        return session.refreshMutex.withLock {
            val request = Request.Builder()
                .url(apiConfig.baseUrl.trimEnd('/') + "/api/v1/auth/refresh")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody(jsonType))
                .build()
            runCatching {
                refreshClient.newCall(request).execute().use { res ->
                    if (res.code != 200) return@withLock false
                    val (success, dataEl, _) = extractEnvelope(res.body?.string().orEmpty())
                    if (!success || dataEl == null || dataEl is JsonNull) return@withLock false
                    val parsed = runCatching {
                        json.decodeFromJsonElement(TokenResponseDto.serializer(), dataEl)
                    }.getOrNull() ?: return@withLock false
                    session.saveRefreshedToken(parsed.token, ServerTime.toEpochMs(parsed.expiresAt))
                    true
                }
            }.getOrDefault(false)
        }
    }

    private fun fallbackMessage(http: Int): String = when (http) {
        401 -> "نشست شما منقضی شده است؛ دوباره وارد شوید."
        402 -> "اعتبار کافی نیست."
        403 -> "دسترسی مجاز نیست."
        404 -> "منبع پیدا نشد."
        429 -> "درخواست‌ها زیاد است؛ کمی بعد تلاش کنید."
        in 500..599 -> "خطای داخلی سرور؛ بعداً تلاش کنید."
        else -> "خطای ناشناخته سرور."
    }
}

/** DTO کوچک پاسخ refresh — decode در [ApiClient.refreshSession]. */
@kotlinx.serialization.Serializable
internal data class TokenResponseDto(
    @kotlinx.serialization.SerialName("token") val token: String,
    @kotlinx.serialization.SerialName("expires_at") val expiresAt: String
)

/** تبدیل تاریخ سرور «Y-m-d H:i:s» (Asia/Tehran) به epoch ms — فقط برای TTL محلی. */
object ServerTime {
    private val formatter = java.time.format.DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(java.time.ZoneId.of("Asia/Tehran"))

    fun toEpochMs(serverDateTime: String): Long = runCatching {
        java.time.LocalDateTime.parse(serverDateTime, formatter)
            .atZone(java.time.ZoneId.of("Asia/Tehran"))
            .toInstant().toEpochMilli()
    }.getOrDefault(0L)
}
