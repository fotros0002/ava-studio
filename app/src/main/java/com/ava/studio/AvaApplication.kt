package com.ava.studio

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ava.studio.audio.recording.RecordingService
import com.ava.studio.feature.transcription.TranscriptionOrchestrator
import com.ava.studio.feature.transcription.TranscriptionService
import com.ava.studio.worker.TempCleanupWorker
import dagger.hilt.android.HiltAndroidApp
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class AvaApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var transcriptionOrchestrator: TranscriptionOrchestrator

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        scheduleTempCleanup()
        // بازیابی وضعیت پس از Restart: پردازش نیمه‌کاره به‌صورت قابل ادامه علامت می‌خورد.
        transcriptionOrchestrator.restoreInterruptedTask()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val recording = NotificationChannel(
            RecordingService.CHANNEL_RECORDING,
            getString(R.string.notif_channel_recording),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = getString(R.string.notif_channel_recording_desc) }
        val playback = NotificationChannel(
            RecordingService.CHANNEL_PLAYBACK,
            getString(R.string.notif_channel_playback),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = getString(R.string.notif_channel_playback_desc) }
        nm.createNotificationChannel(recording)
        nm.createNotificationChannel(playback)
        TranscriptionService.ensureChannel(this)
    }

    private fun scheduleTempCleanup() {
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ava_temp_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TempCleanupWorker>(1, TimeUnit.DAYS).build()
        )
    }
}
