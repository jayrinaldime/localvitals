package com.watchcompanion.app.ble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.watchcompanion.app.MainActivity
import com.watchcompanion.app.R
import com.watchcompanion.app.WatchCompanionApp
import com.watchcompanion.app.domain.StrengthProgressionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android `connectedDevice` Foreground Service keeping `HK13_XXXX` `0x77`/`0x78` live workout
 * telemetry alive when the phone screen is locked or the app is backgrounded.
 */
class WorkoutBleForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        ensureChannel()
        val controller = (application as WatchCompanionApp).container.workoutBleSessionController
        val initial = controller.state.value
        startForeground(
            NOTIFICATION_ID,
            buildNotification(initial),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                val manager = getSystemService(NotificationManager::class.java)
                controller.state.collect { state ->
                    if (!state.isActive) {
                        stopSelfCleanly()
                    } else {
                        manager?.notify(NOTIFICATION_ID, buildNotification(state))
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        observerJob?.cancel()
        observerJob = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(state: LiveWorkoutState): Notification {
        val bpmText = state.bpm?.let { "$it BPM" } ?: "— BPM"
        val elapsedText = StrengthProgressionHelper.formatDurationMmSs(state.elapsedSec)
        val title = getString(R.string.notification_workout_active_title, bpmText, elapsedText)

        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_WORKOUT)
            state.sessionClientUuid?.let { putExtra(MainActivity.EXTRA_ACTIVE_SESSION_UUID, it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(getString(R.string.notification_workout_active_body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_workout_ble_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_workout_ble_desc)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "workout_ble_active"
        const val NOTIFICATION_ID = 7004
        const val TAB_WORKOUT = "workout"
        private const val ACTION_STOP = "com.watchcompanion.app.action.STOP_WORKOUT_BLE"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, WorkoutBleForegroundService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, WorkoutBleForegroundService::class.java).apply {
                        action = ACTION_STOP
                    }
                )
            }
        }
    }
}
