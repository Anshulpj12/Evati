package com.evati.part3.alerts

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.evati.part3.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Notification channels registered by Evati Part 3 for hospital emergency dispatches and
 * nearby driver proximity warnings.
 */
object EvatiNotificationChannels {
    const val HOSPITAL_EMERGENCY_CHANNEL_ID = "evati_hospital_emergency"
    const val NEARBY_ALERT_CHANNEL_ID = "evati_nearby_alert"
    const val PROXIMITY_ALERT_CHANNEL_ID = NEARBY_ALERT_CHANNEL_ID

    /**
     * Ensures both high-priority Evati emergency notification channels exist on Android 8.0+.
     */
    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val hospitalChannel = NotificationChannel(
            HOSPITAL_EMERGENCY_CHANNEL_ID,
            "Hospital Emergency Dispatches",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Critical crash and SOS dispatches routed to verified hospitals."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 350L, 150L, 350L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(alarmSound, audioAttributes)
        }

        val nearbyChannel = NotificationChannel(
            NEARBY_ALERT_CHANNEL_ID,
            "Nearby Crash Warnings",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Safety alerts for active drivers within ~10 km of a reported crash."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 250L, 120L, 250L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(alarmSound, audioAttributes)
        }

        manager.createNotificationChannel(hospitalChannel)
        manager.createNotificationChannel(nearbyChannel)
    }
}

/**
 * Firebase Cloud Messaging service that persists device tokens and displays high-priority
 * emergency dispatch and nearby accident notifications.
 */
class EvatiFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        FirebaseEmergencyDispatchRepository.cacheFcmToken(applicationContext, token)

        if (FirebaseApp.getApps(applicationContext).isEmpty()) return
        val currentUid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        if (currentUid.isNullOrBlank()) return

        runCatching {
            FirebaseFirestore.getInstance()
                .collection("user_locations")
                .document(currentUid)
                .set(
                    mapOf(
                        "uid" to currentUid,
                        "fcmToken" to token,
                        "updatedAtEpochMs" to System.currentTimeMillis()
                    ),
                    SetOptions.merge()
                )
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        EvatiNotificationChannels.ensureChannels(applicationContext)

        val mergedPayload = LinkedHashMap<String, String>(message.data)
        message.notification?.title?.takeIf { it.isNotBlank() }?.let { title ->
            mergedPayload.putIfAbsent("title", title)
        }
        message.notification?.body?.takeIf { it.isNotBlank() }?.let { body ->
            mergedPayload.putIfAbsent("body", body)
        }

        val parsed = NotificationPayloadParser.parseIncomingPush(mergedPayload)
        if (!hasNotificationPermission()) return

        val launchIntent = (packageManager.getLaunchIntentForPackage(packageName) ?: Intent()).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ALERT_ID, parsed.alertId)
            putExtra(EXTRA_PUSH_TYPE, parsed.type.name)
        }

        val notificationId = if (parsed.alertId.isNotBlank()) {
            parsed.alertId.hashCode()
        } else {
            (System.currentTimeMillis() and 0x7FFFFFFFL).toInt()
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val category = when (parsed.type) {
            PushNotificationType.HOSPITAL_EMERGENCY -> NotificationCompat.CATEGORY_ALARM
            PushNotificationType.NEARBY_ALERT -> NotificationCompat.CATEGORY_EVENT
            PushNotificationType.ALERT_STATUS_UPDATE,
            PushNotificationType.GENERAL -> NotificationCompat.CATEGORY_STATUS
        }

        val notification = NotificationCompat.Builder(this, parsed.channelId)
            .setSmallIcon(R.drawable.ic_evati_emergency)
            .setContentTitle(parsed.title)
            .setContentText(parsed.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(parsed.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(category)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(this).notify(notificationId, notification)
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val EXTRA_ALERT_ID = "evati_extra_alert_id"
        const val EXTRA_PUSH_TYPE = "evati_extra_push_type"
    }
}
