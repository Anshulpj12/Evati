package com.evati.part2.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Receives AlarmManager deadline wakeups and interactive notification actions, forwarding them
 * to [JourneyMonitoringService].
 */
class SafetyTimerAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val serviceAction = when (action) {
            ACTION_TIMER_DEADLINE -> JourneyMonitoringService.ACTION_CHECK_TIMER_DEADLINE
            ACTION_IM_SAFE -> JourneyMonitoringService.ACTION_MARK_SAFE
            ACTION_EXTEND_TIMER -> JourneyMonitoringService.ACTION_EXTEND_TIMER
            ACTION_MANUAL_SOS -> JourneyMonitoringService.ACTION_MANUAL_SOS
            else -> return
        }
        val serviceIntent = Intent(context, JourneyMonitoringService::class.java).apply {
            this.action = serviceAction
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }

    companion object {
        const val ACTION_TIMER_DEADLINE = "com.evati.part2.action.TIMER_DEADLINE"
        const val ACTION_IM_SAFE = "com.evati.part2.action.IM_SAFE"
        const val ACTION_EXTEND_TIMER = "com.evati.part2.action.EXTEND_TIMER"
        const val ACTION_MANUAL_SOS = "com.evati.part2.action.MANUAL_SOS"
    }
}
