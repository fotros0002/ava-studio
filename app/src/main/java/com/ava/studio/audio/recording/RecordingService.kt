package com.ava.studio.audio.recording

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ava.studio.MainActivity
import com.ava.studio.R
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.domain.model.RecordingState
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service (microphone type) keeping recordings alive in the
 * background / screen-off, with a permanent controllable notification.
 */
@AndroidEntryPoint
class RecordingService : Service() {

    @Inject lateinit var engine: RecorderEngine

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // A microphone foreground service cannot be started without
                // the runtime RECORD_AUDIO permission (Android 14+).
                if (!com.ava.studio.core.permissions.Permissions.hasRecordAudio(this)) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                startInForeground()
                observeJob?.cancel()
                observeJob = serviceScope.launch {
                    engine.state.collect { state ->
                        if (state == RecordingState.Idle) {
                            stopSelf()
                        } else {
                            postNotification(state)
                        }
                    }
                }
            }
            ACTION_PAUSE -> engine.pause()
            ACTION_RESUME -> engine.resume()
            ACTION_STOP, ACTION_CANCEL -> {
                // stop()/cancel() join the worker thread and finalize the encoded
                // file — must not run on the main thread (ANR risk for long takes).
                serviceScope.launch(Dispatchers.Default) {
                    if (intent?.action == ACTION_STOP) engine.stop() else engine.cancel()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val notification = buildNotification(RecordingState.Recording(0))
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )
    }

    private fun postNotification(state: RecordingState) {
        val notificationManager = androidx.core.app.NotificationManagerCompat.from(this)
        runCatching {
            // POST_NOTIFICATIONS is a runtime permission on Android 13+; the FGS
            // keeps running even if the user declined, we just skip the update.
            // The check is inlined here so lint's permission flow analysis sees it.
            val notificationsGranted =
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        this, android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                } else {
                    true
                }
            if (notificationsGranted) {
                notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    private fun buildNotification(state: RecordingState): Notification {
        val (title, text) = when (state) {
            is RecordingState.Paused ->
                getString(R.string.notif_paused) to TimeUtils.formatHms(state.elapsedMs)
            is RecordingState.Recording ->
                getString(R.string.notif_recording) to TimeUtils.formatHms(state.elapsedMs)
            is RecordingState.Preparing ->
                getString(R.string.notif_preparing) to ""
            is RecordingState.Stopping ->
                getString(R.string.notif_stopping) to ""
            else -> getString(R.string.app_name) to ""
        }

        val contentIntent = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        when (state) {
            is RecordingState.Recording -> {
                builder.addAction(0, getString(R.string.notif_action_pause), serviceAction(ACTION_PAUSE, 21))
                builder.addAction(0, getString(R.string.notif_action_stop), serviceAction(ACTION_STOP, 22))
            }
            is RecordingState.Paused -> {
                builder.addAction(0, getString(R.string.notif_action_resume), serviceAction(ACTION_RESUME, 23))
                builder.addAction(0, getString(R.string.notif_action_stop), serviceAction(ACTION_STOP, 22))
            }
            else -> { }
        }
        return builder.build()
    }

    private fun serviceAction(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, RecordingService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    override fun onDestroy() {
        observeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_RECORDING = "ava_recording"
        const val CHANNEL_PLAYBACK = "ava_playback"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.ava.studio.action.START_RECORDING"
        const val ACTION_PAUSE = "com.ava.studio.action.PAUSE_RECORDING"
        const val ACTION_RESUME = "com.ava.studio.action.RESUME_RECORDING"
        const val ACTION_STOP = "com.ava.studio.action.STOP_RECORDING"
        const val ACTION_CANCEL = "com.ava.studio.action.CANCEL_RECORDING"

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, RecordingService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
