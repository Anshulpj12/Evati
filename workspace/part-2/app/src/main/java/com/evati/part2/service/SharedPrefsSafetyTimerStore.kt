package com.evati.part2.service

import android.content.Context
import android.content.SharedPreferences
import com.evati.part2.contract.TriggerSource
import com.evati.part2.detection.PersistedSafetyTimerState
import com.evati.part2.detection.SafetyTimerStore
import com.evati.part2.detection.TimerStatus

/**
 * SharedPreferences-backed implementation of [SafetyTimerStore] so countdown deadlines,
 * extension counts, and SOS-sent flags survive process death and restarts.
 */
class SharedPrefsSafetyTimerStore(context: Context) : SafetyTimerStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): PersistedSafetyTimerState? {
        if (!prefs.contains(KEY_STATUS)) return null
        val statusName = prefs.getString(KEY_STATUS, TimerStatus.IDLE.name) ?: TimerStatus.IDLE.name
        val status = TimerStatus.entries.firstOrNull { it.name == statusName } ?: TimerStatus.IDLE
        val triggerName = prefs.getString(KEY_TRIGGER_SOURCE, null)
        val triggerSource = triggerName?.let { name ->
            TriggerSource.entries.firstOrNull { it.name == name }
        }
        return PersistedSafetyTimerState(
            journeyId = prefs.getString(KEY_JOURNEY_ID, "").orEmpty(),
            status = status,
            deadlineEpochMs = prefs.getLong(KEY_DEADLINE_MS, 0L),
            extensionsUsed = prefs.getInt(KEY_EXTENSIONS_USED, 0),
            sosSentForJourney = prefs.getBoolean(KEY_SOS_SENT, false),
            speedBeforeDropKmh = Double.fromBits(prefs.getLong(KEY_SPEED_BEFORE_BITS, 0.0.toRawBits())),
            speedAfterDropKmh = Double.fromBits(prefs.getLong(KEY_SPEED_AFTER_BITS, 0.0.toRawBits())),
            latitude = Double.fromBits(prefs.getLong(KEY_LATITUDE_BITS, 0.0.toRawBits())),
            longitude = Double.fromBits(prefs.getLong(KEY_LONGITUDE_BITS, 0.0.toRawBits())),
            triggerSource = triggerSource
        )
    }

    override fun save(state: PersistedSafetyTimerState) {
        prefs.edit()
            .putString(KEY_JOURNEY_ID, state.journeyId)
            .putString(KEY_STATUS, state.status.name)
            .putLong(KEY_DEADLINE_MS, state.deadlineEpochMs)
            .putInt(KEY_EXTENSIONS_USED, state.extensionsUsed)
            .putBoolean(KEY_SOS_SENT, state.sosSentForJourney)
            .putLong(KEY_SPEED_BEFORE_BITS, state.speedBeforeDropKmh.toRawBits())
            .putLong(KEY_SPEED_AFTER_BITS, state.speedAfterDropKmh.toRawBits())
            .putLong(KEY_LATITUDE_BITS, state.latitude.toRawBits())
            .putLong(KEY_LONGITUDE_BITS, state.longitude.toRawBits())
            .putString(KEY_TRIGGER_SOURCE, state.triggerSource?.name)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "evati_part2_safety_timer"
        private const val KEY_JOURNEY_ID = "journey_id"
        private const val KEY_STATUS = "status"
        private const val KEY_DEADLINE_MS = "deadline_ms"
        private const val KEY_EXTENSIONS_USED = "extensions_used"
        private const val KEY_SOS_SENT = "sos_sent"
        private const val KEY_SPEED_BEFORE_BITS = "speed_before_bits"
        private const val KEY_SPEED_AFTER_BITS = "speed_after_bits"
        private const val KEY_LATITUDE_BITS = "latitude_bits"
        private const val KEY_LONGITUDE_BITS = "longitude_bits"
        private const val KEY_TRIGGER_SOURCE = "trigger_source"
    }
}
