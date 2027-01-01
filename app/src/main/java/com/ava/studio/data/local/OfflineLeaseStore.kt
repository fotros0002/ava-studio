package com.ava.studio.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ava.studio.core.network.ApiJson
import com.ava.studio.data.remote.dto.LeaseResponse
import com.ava.studio.di.AvaFilesDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** یک مصرف آفلاین در صف sync — دقیقاً فرمت رویداد قرارداد offline/sync. */
@Serializable
data class OfflineEvent(
    val eventUuid: String,
    val jobUuid: String,
    val durationSeconds: Long,
    val occurredAt: String,
    val sourceType: String
)

@Serializable
data class OfflineState(
    val lease: LeaseResponse? = null,
    /** امضا در لحظهٔ دریافت معتبر بوده؟ (هر بار مصرف مجدد تأیید می‌شود) */
    val signatureVerified: Boolean = false,
    val verifiedAtMs: Long = 0,
    /** جمع ثانیه‌های صف محلی — نباید از سقف باقیمانده lease بیشتر شود. */
    val queuedSeconds: Long = 0,
    /** lease_consumed_minutes آخرین sync موفق (نگه‌داشت برای سقف محلی). */
    val serverConsumedMinutes: Int = 0,
    val events: List<OfflineEvent> = emptyList(),
    /** batch_uuidهایی که پاسخ موفق گرفته‌اند (حذف از صف انجام شده). */
    val pendingBatchUuid: String? = null,
    /** سقف و انقضای استخراج‌شده از payload امضاشده — تنها منبع حقیقت سقف. */
    val payloadQuotaMinutes: Int = 0,
    val payloadExpiresAtMs: Long = 0
)

/**
 * مخزن محلی مجوز آفلاین + صف رویدادهای مصرف.
 *
 * قواعد (قرارداد OFFLINE_LICENSE_FLOW):
 * - امضا هنگام هر بارگیری از store با Ed25519 تأیید می‌شود؛ lease دستکاری‌شده
 *   بلافاصله دور ریخته می‌شود.
 * - سقف محلی: queuedSeconds + serverConsumedMinutes*60 ≤ quotaMinutes*60.
 */
@Singleton
class OfflineLeaseStore @Inject constructor(
    @AvaFilesDir filesDir: File
) {
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val key = stringPreferencesKey("offline_lease_v1")
    private val json = ApiJson
    private val mutex = Mutex()

    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = ioScope
    ) { File(filesDir, "ava_offline_lease.preferences_pb") }

    private val _state = MutableStateFlow(OfflineState())
    val state: StateFlow<OfflineState> = _state.asStateFlow()

    suspend fun load() {
        val raw = store.data.first()[key].orEmpty()
        val parsed = runCatching {
            if (raw.isBlank()) OfflineState() else json.decodeFromString<OfflineState>(raw)
        }.getOrDefault(OfflineState())
        // lease دستکاری‌شده/خراب → دور ریخته می‌شود (امضا دوباره تأیید می‌شود)
        val safe = if (parsed.lease != null && !verifyStored(parsed)) {
            OfflineState()
        } else parsed
        _state.value = safe
    }

    private fun verifyStored(s: OfflineState): Boolean {
        val lease = s.lease ?: return false
        return com.ava.studio.core.security.OfflineLeaseVerifier.verify(
            lease.payload, lease.signature, lease.publicKey
        )
    }

    /**
     * سقف/انقضا فقط از **payload امضاشده** خوانده می‌شود (org.json روی JSON کانونیکال)؛
     * فیلدهای پاکتِ بیرونِ امضا فقط نمایشی‌اند — رسید دستکاری‌شده با سقف دروغین پذیرفته نمی‌شود.
     */
    private fun parsePayload(lease: LeaseResponse): Triple<Int, Long, String>? = runCatching {
        val obj = org.json.JSONObject(lease.payload)
        Triple(
            obj.optInt("quota_minutes"),
            com.ava.studio.core.network.ServerTime.toEpochMs(obj.optString("expires_at")),
            obj.optString("lease_uuid")
        )
    }.getOrNull()

    private suspend fun persist(s: OfflineState) {
        store.edit { it[key] = json.encodeToString(s) }
        _state.value = s
    }

    suspend fun saveLease(lease: LeaseResponse): Boolean {
        val candidate = OfflineState(lease = lease, verifiedAtMs = System.currentTimeMillis())
        val ok = verifyStored(candidate)
        if (ok) {
            val parsed = parsePayload(lease)
            if (parsed == null || parsed.first <= 0) return false
            persist(
                candidate.copy(
                    signatureVerified = true,
                    payloadQuotaMinutes = parsed.first,
                    payloadExpiresAtMs = parsed.second
                )
            )
        }
        return ok
    }

    suspend fun current(): OfflineState = mutex.withLock { _state.value }

    /** event در صف اگر سقف محلی اجازه دهد؛ true یعنی پذیرفته شد. */
    suspend fun enqueueEvent(event: OfflineEvent): Boolean = mutex.withLock {
        val s = _state.value
        val lease = s.lease ?: return@withLock false
        val quotaSeconds = s.payloadQuotaMinutes * 60L
        val serverConsumedSeconds = s.serverConsumedMinutes * 60L
        if (serverConsumedSeconds + s.queuedSeconds + event.durationSeconds > quotaSeconds) {
            return@withLock false
        }
        persist(
            s.copy(
                events = s.events + event,
                queuedSeconds = s.queuedSeconds + event.durationSeconds
            )
        )
        true
    }

    suspend fun pendingEvents(limit: Int = 200): List<OfflineEvent> = mutex.withLock {
        _state.value.events.take(limit)
    }

    suspend fun markBatchSent(batchUuid: String) = mutex.withLock {
        persist(_state.value.copy(pendingBatchUuid = batchUuid))
    }

    /** پس از پاسخ موفق sync: رویدادهای ارسال‌شده حذف و مقادیر سرور ذخیره می‌شوند. */
    suspend fun onSyncAccepted(acceptedUuids: List<String>, serverConsumedMinutes: Int) = mutex.withLock {
        val s = _state.value
        persist(
            s.copy(
                events = s.events.filterNot { it.eventUuid in acceptedUuids },
                queuedSeconds = (s.queuedSeconds - s.events
                    .filter { it.eventUuid in acceptedUuids }
                    .sumOf { it.durationSeconds }).coerceAtLeast(0),
                serverConsumedMinutes = serverConsumedMinutes,
                pendingBatchUuid = null
            )
        )
    }

    /** پاسخ sync با خطای قابل retry نبود → batch را رها کن (رویدادها می‌مانند). */
    suspend fun clearPendingBatch() = mutex.withLock {
        persist(_state.value.copy(pendingBatchUuid = null))
    }

    suspend fun clearLease() = mutex.withLock {
        persist(OfflineState())
    }
}

/** Flow برای UI — بدون تعلیق. */
val OfflineLeaseStore.stateFlow: Flow<OfflineState> get() = state
