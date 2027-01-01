package com.ava.studio.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ava.studio.data.files.AudioFileManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Periodic housekeeping: removes stale temp files (crash leftovers, old encodes). */
@HiltWorker
class TempCleanupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val fileManager: AudioFileManager
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        runCatching { fileManager.cleanupTempFiles() }
        return Result.success()
    }
}
