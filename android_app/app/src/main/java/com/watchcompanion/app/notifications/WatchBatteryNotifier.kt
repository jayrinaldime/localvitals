package com.watchcompanion.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.watchcompanion.app.MainActivity
import com.watchcompanion.app.R
import com.watchcompanion.app.core.Clock
import com.watchcompanion.app.core.SystemClock
import com.watchcompanion.app.data.prefs.PreferencesRepository
import kotlinx.coroutines.flow.first

interface BatteryAlertNotifier {
    suspend fun onBatteryReading(levelPct: Int, isCharging: Boolean)
}

object NoOpBatteryAlertNotifier : BatteryAlertNotifier {
    override suspend fun onBatteryReading(levelPct: Int, isCharging: Boolean) = Unit
}

class WatchBatteryNotifier(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val clock: Clock = SystemClock()
) : BatteryAlertNotifier {

    override suspend fun onBatteryReading(levelPct: Int, isCharging: Boolean) {
        val prefs = preferencesRepository.preferencesFlow.first()
        when (
            val decision = LowBatteryAlertEvaluator.evaluate(
                enabled = prefs.lowBatteryAlertEnabled,
                thresholdPct = prefs.lowBatteryThresholdPct,
                notifiedCycle = prefs.lowBatteryNotifiedCycle,
                levelPct = levelPct,
                isCharging = isCharging
            )
        ) {
            is LowBatteryAlertDecision.Notify -> {
                if (postNotification(decision.levelPct, decision.thresholdPct)) {
                    preferencesRepository.setLowBatteryNotifiedCycle(
                        notified = true,
                        notifiedAtUtc = clock.nowEpochSeconds()
                    )
                }
            }
            LowBatteryAlertDecision.DismissAndResetCycle -> {
                dismiss()
                preferencesRepository.setLowBatteryNotifiedCycle(notified = false, notifiedAtUtc = null)
            }
            LowBatteryAlertDecision.NoOp -> Unit
        }
    }

    private fun postNotification(levelPct: Int, thresholdPct: Int): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        ensureChannel()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_INITIAL_TAB, TAB_SETTINGS)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.notification_low_battery_title, levelPct))
            .setContentText(context.getString(R.string.notification_low_battery_body, levelPct, thresholdPct))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        return true
    }

    fun dismiss() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_battery_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_battery_desc)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "watch_battery_alerts"
        const val NOTIFICATION_ID = 7003
        const val TAB_SETTINGS = "settings"
    }
}
