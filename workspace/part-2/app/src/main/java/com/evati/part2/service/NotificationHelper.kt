package com.evati.part2.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evati.part2.R
import com.evati.part2.ui.SafetyCheckPromptActivity

/**
 * Creates notification channels and builds the persistent foreground monitoring notification
 * plus the interactive crash safety countdown notification.
 */
class NotificationHelper(private val context: Context) {

    private val manager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannels() {
        val monitoringChannel = NotificationChannel(
            CHANNEL_MONITORING_ID,
            context.getString(R.string.channel_monitoring_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_monitoring_desc)
            setShowBadge(false)
        }

        val safetyAlertChannel = NotificationChannel(
            CHANNEL_SAFETY_ALERT_ID,
            context.getString(R.string.channel_safety_alert_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_safety_alert_desc)
            enableVibration(true)
        }

        manager.createNotificationChannel(monitoringChannel)
        manager.createNotificationChannel(safetyAlertChannel)
    }

    fun buildMonitoringNotification(speedKmh: Double): Notification {
        val openIntent = Intent(context, SafetyCheckPromptActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            context,
            REQ_OPEN_UI,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITORING_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Journey Monitoring Active")
            .setContentText("Current speed: %.0f km/h".format(speedKmh))
            .setOngoing(true)
            .setContentIntent(pendingOpen)
            .addAction(
                android.R.drawable.ic_dialog_alert,
                context.getString(R.string.action_manual_sos),
                actionPendingIntent(SafetyTimerAlarmReceiver.ACTION_MANUAL_SOS, REQ_MANUAL_SOS)
            )
            .build()
    }

    fun buildSafetyCheckNotification(remainingSeconds: Long, extensionsRemaining: Int): Notification {
        val fullScreenIntent = Intent(context, SafetyCheckPromptActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingFullScreen = PendingIntent.getActivity(
            context,
            REQ_FULL_SCREEN,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_SAFETY_ALERT_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Are you safe?")
            .setContentText("Emergency alert sends in ${remainingSeconds}s unless cancelled.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(pendingFullScreen)
            .addAction(
                android.R.drawable.checkbox_on_background,
                context.getString(R.string.action_im_safe),
                actionPendingIntent(SafetyTimerAlarmReceiver.ACTION_IM_SAFE, REQ_IM_SAFE)
            )

        val canFullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            manager.canUseFullScreenIntent()
        if (canFullScreen) {
            builder.setFullScreenIntent(pendingFullScreen, true)
        }

        if (extensionsRemaining > 0) {
            builder.addAction(
                android.R.drawable.ic_menu_recent_history,
                context.getString(R.string.action_extend_timer),
                actionPendingIntent(SafetyTimerAlarmReceiver.ACTION_EXTEND_TIMER, REQ_EXTEND)
            )
        }

        builder.addAction(
            android.R.drawable.ic_dialog_alert,
            context.getString(R.string.action_manual_sos),
            actionPendingIntent(SafetyTimerAlarmReceiver.ACTION_MANUAL_SOS, REQ_MANUAL_SOS)
        )

        return builder.build()
    }

    fun showMonitoringNotification(speedKmh: Double) {
        if (!canPostNotifications()) return
        manager.notify(NOTIFICATION_MONITORING_ID, buildMonitoringNotification(speedKmh))
    }

    fun showSafetyCheckNotification(remainingSeconds: Long, extensionsRemaining: Int) {
        if (!canPostNotifications()) return
        manager.notify(
            NOTIFICATION_SAFETY_ALERT_ID,
            buildSafetyCheckNotification(remainingSeconds, extensionsRemaining)
        )
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    fun cancelSafetyCheckNotification() {
        manager.cancel(NOTIFICATION_SAFETY_ALERT_ID)
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, SafetyTimerAlarmReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val CHANNEL_MONITORING_ID = "evati_monitoring"
        const val CHANNEL_SAFETY_ALERT_ID = "evati_safety_alert"
        const val NOTIFICATION_MONITORING_ID = 2001
        const val NOTIFICATION_SAFETY_ALERT_ID = 2002

        private const val REQ_OPEN_UI = 2101
        private const val REQ_FULL_SCREEN = 2102
        private const val REQ_IM_SAFE = 2103
        private const val REQ_EXTEND = 2104
        private const val REQ_MANUAL_SOS = 2105
    }
}
