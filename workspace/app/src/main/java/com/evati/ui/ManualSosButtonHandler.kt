package com.evati.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.evati.service.JourneyMonitoringService

/**
 * Helper triggered by the Manual SOS and Safety Check UI controls to escalate immediately,
 * confirm driver safety, or extend the countdown timer.
 */
object ManualSosButtonHandler {

    fun triggerImmediateSos(context: Context) {
        val intent = Intent(context, JourneyMonitoringService::class.java).apply {
            action = JourneyMonitoringService.ACTION_MANUAL_SOS
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun markDriverSafe(context: Context) {
        val intent = Intent(context, JourneyMonitoringService::class.java).apply {
            action = JourneyMonitoringService.ACTION_MARK_SAFE
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun extendSafetyTimer(context: Context) {
        val intent = Intent(context, JourneyMonitoringService::class.java).apply {
            action = JourneyMonitoringService.ACTION_EXTEND_TIMER
        }
        ContextCompat.startForegroundService(context, intent)
    }
}
