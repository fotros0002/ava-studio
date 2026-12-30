package com.ava.studio.feature.transcription

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ava.studio.MainActivity
import com.ava.studio.R
import dagger.hilt.android.AndroidEntryPoint
import android.app.Service
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service for file transcription (Issue: پردازش پس‌زمینه):
 * closing the transcription screen, navigating elsewhere or leaving the app
 * must never stop a long transcription. The service
 *  - keeps the process alive while the orchestrator runs,
 *  - shows a real progress notification (start / progress / completed / failed),
 *  - offers a real cancel action.
 * The orchestrator owns the work; this service only observes and reports.
 */
@AndroidEntryPoint
class TranscriptionService : Service() {

    @Inject lateinit var orchestrator: TranscriptionOrchestrator

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                orchestrator.cancel()
                // The state collector posts the terminal notification and stops us.
                return START_NOT_STICKY
            }
            else -> {
                startInForeground()
                observeJob?.cancel()
                observeJob = serviceScope.launch {
                    orchestrator.state.collect { state ->
                        when (state.phase) {
                            TranscriptionOrchestrator.Phase.IDLE -> stopSelf()
                            TranscriptionOrchestrator.Phase.COMPLETED,
                            TranscriptionOrchestrator.Phase.FAILED,
                            TranscriptionOrchestrator.Phase.STOPPED,
                            TranscriptionOrchestrator.Phase.CANCELLED -> {
                                postNotification(state, ongoing = false)
                                stopForegroundAfterTerminal()
                            }
                            else -> postNotification(state, ongoing = true)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val notification = buildNotification(orchestrator.state.value, ongoing = true)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    /** Posts the terminal state briefly, then stops the foreground service. */
    private fun stopForegroundAfterTerminal() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun postNotification(state: TranscriptionOrchestrator.TaskState, ongoing: Boolean) {
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(this)
                .notify(NOTIFICATION_ID, buildNotification(state, ongoing))
        }
    }

    private fun buildNotification(
        state: TranscriptionOrchestrator.TaskState,
        ongoing: Boolean
    ): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, TranscriptionService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val running = state.phase in setOf(
            TranscriptionOrchestrator.Phase.QUEUED,
            TranscriptionOrchestrator.Phase.PREPARING,
            TranscriptionOrchestrator.Phase.DECODING,
            TranscriptionOrchestrator.Phase.TRANSCRIBING,
            TranscriptionOrchestrator.Phase.SAVING
        )
        val title = when (state.phase) {
            TranscriptionOrchestrator.Phase.COMPLETED -> "پردازش تکمیل شد"
            TranscriptionOrchestrator.Phase.FAILED -> "پردازش با خطا مواجه شد"
            TranscriptionOrchestrator.Phase.STOPPED, TranscriptionOrchestrator.Phase.CANCELLED ->
                "پردازش متوقف شد"
            else -> "در حال تبدیل صوت به متن"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(title)
            .setContentText(state.statusText.ifBlank { state.fileName.orEmpty() })
            .setContentIntent(openApp)
            .setOnlyAlertOnce(running)
            .setSilent(running)
            .setOngoing(ongoing)
            .setProgress(100, (state.progress * 100).toInt(), state.progress <= 0f)
        if (running) {
            builder.addAction(0, "لغو پردازش", cancel)
        }
        return builder.build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ava_transcription"
        private const val NOTIFICATION_ID = 2001
        private const val ACTION_CANCEL = "com.ava.studio.transcription.CANCEL"

        /**
         * Starts the transcription foreground service. Must be called while the
         * app is in the foreground (UI-triggered start). Safe to call again.
         */
        fun start(context: Context) {
            val intent = Intent(context, TranscriptionService::class.java)
            context.startForegroundService(intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, TranscriptionService::class.java).setAction(ACTION_CANCEL)
            context.startService(intent)
        }

        /** Creates the notification channel once (called from AvaApplication). */
        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = android.app.NotificationChannel(
                CHANNEL_ID,
                "تبدیل صوت به متن",
                android.app.NotificationManager.IMPORTANCE_LOW
            ).apply { description = "وضعیت پردازش تبدیل صوت به متن" }
            manager.createNotificationChannel(channel)
        }
    }
}
