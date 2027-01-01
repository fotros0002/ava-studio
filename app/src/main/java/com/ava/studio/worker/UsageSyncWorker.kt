package com.ava.studio.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ava.studio.data.billing.TranscriptionBillingManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * تکرار عملیات مالی ناتمام پس از بازیابی شبکه — مأموریت §7/§8.
 *
 * چه چیزی را می‌کشد:
 *  - PendingJobsStore: complete/failهای مانده (همان کلید idempotent → بدون کسر دوباره)
 *  - OfflineLeaseStore: batchهای رویداد مصرف آفلاین (≤200)
 *
 * سیاست: NetworkType.CONNECTED + backoff نمایی؛ نتیجه هرگز fail نمی‌شود تا
 * WorkManager ادامه دهد — در صورت نبود شبکه، نوبت بعدی دوباره تلاش می‌کند.
 */
@HiltWorker
class UsageSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val billing: TranscriptionBillingManager
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        runCatching { billing.recoverPending() }
        runCatching { billing.syncOfflineEvents() }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "ava_usage_sync"

        /** با اتصال شبکه یک‌بار در صف می‌نشیند؛ تکرار با KEEP (بدون صف اضافه). */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<UsageSyncWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
