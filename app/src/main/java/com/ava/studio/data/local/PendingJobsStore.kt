package com.ava.studio.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** وضعیت مالی هر job تبدیل روی دیسک — ضد ازدست‌رفتن اعتبار هنگام کرش/قطعی. */
@Serializable
data class PendingJob(
    val jobUuid: String,
    val recordingId: String? = null,
    val transcriptId: String? = null,
    val durationSeconds: Long = 0,
    val sourceType: String = "file",
    val minutesCost: Int = 0,
    /** RESERVED → (COMPLETE_PENDING | FAIL_PENDING) → (DONE | FAILED_FINAL) */
    val state: String,
    /** آیا متن نهایی محلی کامل ذخیره شده؟ (مبنای تصمیم بازیابی پس از کرش) */
    val resultSaved: Boolean = false,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    companion object {
        const val RESERVED = "RESERVED"
        const val COMPLETE_PENDING = "COMPLETE_PENDING"
        const val DONE = "DONE"
        const val FAIL_PENDING = "FAIL_PENDING"
        const val FAILED_FINAL = "FAILED_FINAL"
    }
}

/**
 * Local Pending Jobs Store — مأموریت §7.
 *
 * بلافاصله پس از reserve روی دیسک می‌نشیند؛ در نبود شبکه، complete/fail در
 * همین store صف می‌شود و `UsageSyncWorker` (WorkManager) با اتصال مجدد همان
 * فراخوانی idempotent را تکرار می‌کند. تکرار هیچ‌گاه دوباره پول کم نمی‌کند
 * (دو لایه سرور: هدر X-Idempotency-Key + UNIQUE job_uuid).
 */
@Singleton
class PendingJobsStore @Inject constructor(
    @AvaFilesDir filesDir: File
) {
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val key = stringPreferencesKey("pending_jobs_v1")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = ioScope
    ) { File(filesDir, "ava_pending_jobs.preferences_pb") }

    private val _jobs = MutableStateFlow<List<PendingJob>>(emptyList())
    val jobs: StateFlow<List<PendingJob>> = _jobs.asStateFlow()

    /** در استارت صدا زده می‌شود تا state درون‌حافظه‌ای از دیسک بخواند. */
    suspend fun load() {
        val raw = store.data.first()[key].orEmpty()
        val list = runCatching {
            if (raw.isBlank()) emptyList() else json.decodeFromString<List<PendingJob>>(raw)
        }.getOrDefault(emptyList())
        _jobs.value = list
    }

    private suspend fun persist(list: List<PendingJob>) {
        store.edit { it[key] = json.encodeToString(list) }
        _jobs.value = list
    }

    suspend fun upsert(job: PendingJob) = mutex.withLock {
        val current = _jobs.value.toMutableList()
        current.removeAll { it.jobUuid == job.jobUuid }
        current.add(job)
        persist(current)
        job
    }

    suspend fun byUuid(jobUuid: String): PendingJob? =
        mutex.withLock { _jobs.value.firstOrNull { it.jobUuid == jobUuid } }

    suspend fun byRecording(recordingId: String): PendingJob? =
        mutex.withLock { _jobs.value.firstOrNull { it.recordingId == recordingId } }

    suspend fun activeJobs(): List<PendingJob> = mutex.withLock {
        _jobs.value.filter {
            it.state in setOf(
                PendingJob.RESERVED, PendingJob.COMPLETE_PENDING, PendingJob.FAIL_PENDING
            )
        }
    }

    suspend fun transition(jobUuid: String, newState: String, lastError: String? = null) = mutex.withLock {
        val current = _jobs.value.toMutableList()
        val index = current.indexOfFirst { it.jobUuid == jobUuid }
        if (index >= 0) {
            val updated = current[index].copy(
                state = newState,
                attempts = current[index].attempts + 1,
                lastError = lastError,
                updatedAtMs = System.currentTimeMillis()
            )
            current[index] = updated
            persist(current)
            updated
        } else null
    }

    suspend fun markResultSaved(jobUuid: String, transcriptId: String?) = mutex.withLock {
        val current = _jobs.value.toMutableList()
        val index = current.indexOfFirst { it.jobUuid == jobUuid }
        if (index >= 0) {
            val updated = current[index].copy(
                resultSaved = true,
                transcriptId = transcriptId ?: current[index].transcriptId,
                updatedAtMs = System.currentTimeMillis()
            )
            current[index] = updated
            persist(current)
            updated
        } else null
    }

    suspend fun remove(jobUuid: String) = mutex.withLock {
        persist(_jobs.value.filterNot { it.jobUuid == jobUuid })
    }
}
