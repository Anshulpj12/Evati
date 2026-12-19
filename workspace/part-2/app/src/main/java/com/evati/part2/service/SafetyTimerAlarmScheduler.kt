package com.evati.part2.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Schedules and cancels the countdown deadline wakeup alarm using [AlarmManager].
 * Falls back cleanly to inexact wakeup when exact alarms are not permitted.
 */
class SafetyTimerAlarmScheduler(private val context: Context) {

    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun scheduleDeadline(deadlineEpochMs: Long) {
        val pendingIntent = deadlinePendingIntent()
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineEpochMs, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineEpochMs, pendingIntent)
        }
    }

    fun cancelDeadline() {
        alarmManager.cancel(deadlinePendingIntent())
    }

    private fun deadlinePendingIntent(): PendingIntent {
        val intent = Intent(context, SafetyTimerAlarmReceiver::class.java).apply {
            action = SafetyTimerAlarmReceiver.ACTION_TIMER_DEADLINE
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_TIMER_DEADLINE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val REQ_TIMER_DEADLINE = 2201
    }
}
