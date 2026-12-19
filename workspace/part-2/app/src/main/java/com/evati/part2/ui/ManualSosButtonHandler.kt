package com.evati.part2.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.evati.part2.service.JourneyMonitoringService

/**
 * Helper triggered by the Manual SOS UI button to escalate immediately without waiting for
 * the safety countdown timer.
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
