package com.evati.detection

import com.evati.model.TriggerSource

/**
 * Persisted state of the safety check timer so a killed/restarted service can recover accurately.
 */
enum class TimerStatus {
    IDLE,
    MONITORING,
    COUNTDOWN_ACTIVE,
    CANCELLED,
    SOS_SENT,
    EXPIRED,
}

data class PersistedSafetyTimerState(
    val journeyId: String = "",
    val status: TimerStatus = TimerStatus.IDLE,
    val deadlineEpochMs: Long = 0L,
    val extensionsUsed: Int = 0,
    val sosSentForJourney: Boolean = false,
    val speedBeforeDropKmh: Double = 0.0,
    val speedAfterDropKmh: Double = 0.0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val triggerSource: TriggerSource? = null,
)

/**
 * Storage abstraction so pure JVM tests use [InMemorySafetyTimerStore] while Android uses
 * SharedPreferences.
 */
interface SafetyTimerStore {
    fun load(): PersistedSafetyTimerState?
    fun save(state: PersistedSafetyTimerState)
    fun clear()
}

class InMemorySafetyTimerStore : SafetyTimerStore {
    private var snapshot: PersistedSafetyTimerState? = null
    override fun load(): PersistedSafetyTimerState? = snapshot
    override fun save(state: PersistedSafetyTimerState) {
        snapshot = state
    }

    override fun clear() {
        snapshot = null
    }
}

sealed class StartCountdownResult {
    data class Started(val deadlineEpochMs: Long, val remainingMs: Long) : StartCountdownResult()
    data object AlreadyActive : StartCountdownResult()
    data object BlockedSosAlreadySent : StartCountdownResult()
    data object NotMonitoring : StartCountdownResult()
}

sealed class ExtendTimerResult {
    data class Extended(val newDeadlineEpochMs: Long, val extensionsUsed: Int, val remainingMs: Long) :
        ExtendTimerResult()

    data object LimitReached : ExtendTimerResult()
    data object NotActive : ExtendTimerResult()
}

sealed class SosEvent {
    data class Trigger(
        val journeyId: String,
        val triggerSource: TriggerSource,
        val speedBeforeDropKmh: Double,
        val speedAfterDropKmh: Double,
        val latitude: Double,
        val longitude: Double,
        val triggeredAtEpochMs: Long,
    ) : SosEvent()
}

sealed class TimerTickResult {
    data class Counting(val remainingMs: Long, val extensionsUsed: Int) : TimerTickResult()
    data class SosTriggered(val event: SosEvent.Trigger) : TimerTickResult()
    data object CancelledByRecovery : TimerTickResult()
    data object BlockedSosAlreadySent : TimerTickResult()
    data object Inactive : TimerTickResult()
}

sealed class ManualSosResult {
    data class SosTriggered(val event: SosEvent.Trigger) : ManualSosResult()
    data object BlockedSosAlreadySent : ManualSosResult()
}

sealed class RestartRecoveryResult {
    data object NothingToRestore : RestartRecoveryResult()
    data class Resumed(val remainingMs: Long, val deadlineEpochMs: Long, val extensionsUsed: Int) :
        RestartRecoveryResult()

    data class TriggerSosWithinGrace(val event: SosEvent.Trigger) : RestartRecoveryResult()
    data object ExpiredNoSos : RestartRecoveryResult()
}

/**
 * Pure state machine managing the safety check countdown, extensions, auto-cancel on recovery,
 * manual SOS, restart recovery, and the at-most-one-SOS-per-journey guarantee.
 *
 * Contains NO Android imports.
 */
class SafetyTimerManager(
    private val config: CrashDetectionConfig = CrashDetectionConfig(),
    private val store: SafetyTimerStore = InMemorySafetyTimerStore(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private var state: PersistedSafetyTimerState = store.load() ?: PersistedSafetyTimerState()

    val currentState: PersistedSafetyTimerState get() = state

    /**
     * Binds the manager to a journey and enters [TimerStatus.MONITORING] unless a countdown is
     * already active or an SOS has already been sent for that same journey.
     */
    fun beginJourney(journeyId: String) {
        if (state.journeyId == journeyId &&
            (state.sosSentForJourney || state.status == TimerStatus.COUNTDOWN_ACTIVE)
        ) {
            return
        }
        if (state.journeyId != journeyId || state.status != TimerStatus.MONITORING) {
            state = PersistedSafetyTimerState(journeyId = journeyId, status = TimerStatus.MONITORING)
            store.save(state)
        }
    }

    /**
     * Stops journey monitoring. Refused while a safety countdown is active so the driver cannot
     * accidentally suppress an in-progress crash check.
     */
    fun stopJourney(): Boolean {
        if (state.status == TimerStatus.COUNTDOWN_ACTIVE) {
            return false
        }
        state = state.copy(
            status = TimerStatus.IDLE,
            deadlineEpochMs = 0L,
            extensionsUsed = 0,
        )
        store.save(state)
        return true
    }

    /**
     * Starts a 30-second safety countdown after a confirmed sudden speed drop.
     * Only allowed when [TimerStatus.MONITORING] is active for [journeyId].
     */
    fun startCountdown(
        journeyId: String,
        speedBeforeDropKmh: Double,
        speedAfterDropKmh: Double,
        latitude: Double,
        longitude: Double,
        nowMs: Long = clockMs(),
    ): StartCountdownResult {
        if (state.journeyId == journeyId && state.sosSentForJourney) {
            return StartCountdownResult.BlockedSosAlreadySent
        }
        if (state.journeyId == journeyId && state.status == TimerStatus.COUNTDOWN_ACTIVE) {
            return StartCountdownResult.AlreadyActive
        }
        if (state.journeyId != journeyId || state.status != TimerStatus.MONITORING) {
            return StartCountdownResult.NotMonitoring
        }

        val deadline = nowMs + config.countdownDurationMs

        state = PersistedSafetyTimerState(
            journeyId = journeyId,
            status = TimerStatus.COUNTDOWN_ACTIVE,
            deadlineEpochMs = deadline,
            extensionsUsed = 0,
            sosSentForJourney = false,
            speedBeforeDropKmh = speedBeforeDropKmh,
            speedAfterDropKmh = speedAfterDropKmh,
            latitude = latitude,
            longitude = longitude,
            triggerSource = null,
        )
        store.save(state)
        return StartCountdownResult.Started(
            deadlineEpochMs = deadline,
            remainingMs = config.countdownDurationMs,
        )
    }

    /**
     * Extends the active countdown by +60 s, up to [CrashDetectionConfig.maxExtensions] (3) times.
     */
    fun extendTimer(nowMs: Long = clockMs()): ExtendTimerResult {
        if (state.status != TimerStatus.COUNTDOWN_ACTIVE) {
            return ExtendTimerResult.NotActive
        }
        if (state.extensionsUsed >= config.maxExtensions) {
            return ExtendTimerResult.LimitReached
        }

        val baseDeadline = maxOf(state.deadlineEpochMs, nowMs)
        val newDeadline = baseDeadline + config.extensionDurationMs
        val newExtensions = state.extensionsUsed + 1
        state = state.copy(
            deadlineEpochMs = newDeadline,
            extensionsUsed = newExtensions,
        )
        store.save(state)
        return ExtendTimerResult.Extended(
            newDeadlineEpochMs = newDeadline,
            extensionsUsed = newExtensions,
            remainingMs = (newDeadline - nowMs).coerceAtLeast(0L),
        )
    }

    /**
     * Cancels an active countdown because the driver tapped "I'm safe" and returns to monitoring.
     * Returns true if an active countdown was cancelled.
     */
    fun cancelAsSafe(): Boolean {
        if (state.status != TimerStatus.COUNTDOWN_ACTIVE) {
            return false
        }
        state = state.copy(
            status = TimerStatus.MONITORING,
            deadlineEpochMs = 0L,
            extensionsUsed = 0,
        )
        store.save(state)
        return true
    }

    /**
     * Auto-cancels an active countdown if a valid (accuracy <= 25 m) fix shows recovery speed
     * and returns to monitoring.
     */
    fun onSpeedUpdate(
        speedKmh: Double,
        accuracyMeters: Float,
        nowMs: Long = clockMs(),
    ): TimerTickResult {
        if (state.status != TimerStatus.COUNTDOWN_ACTIVE) {
            return TimerTickResult.Inactive
        }
        if (!accuracyMeters.isNaN() && accuracyMeters >= 0f &&
            accuracyMeters <= config.maxAccuracyMeters &&
            !speedKmh.isNaN() && !speedKmh.isInfinite() &&
            speedKmh >= config.recoverySpeedKmh
        ) {
            state = state.copy(
                status = TimerStatus.MONITORING,
                deadlineEpochMs = 0L,
                extensionsUsed = 0,
            )
            store.save(state)
            return TimerTickResult.CancelledByRecovery
        }
        return tick(nowMs)
    }

    /**
     * Advances the countdown clock and triggers [TriggerSource.AUTO_TIMER_EXPIRED] once the
     * deadline is reached (if no SOS was already sent for this journey).
     */
    fun tick(nowMs: Long = clockMs()): TimerTickResult {
        if (state.status != TimerStatus.COUNTDOWN_ACTIVE) {
            return TimerTickResult.Inactive
        }
        val remaining = state.deadlineEpochMs - nowMs
        if (remaining > 0L) {
            return TimerTickResult.Counting(
                remainingMs = remaining,
                extensionsUsed = state.extensionsUsed,
            )
        }
        if (state.sosSentForJourney) {
            state = state.copy(status = TimerStatus.EXPIRED, deadlineEpochMs = 0L)
            store.save(state)
            return TimerTickResult.BlockedSosAlreadySent
        }

        val event = SosEvent.Trigger(
            journeyId = state.journeyId,
            triggerSource = TriggerSource.AUTO_TIMER_EXPIRED,
            speedBeforeDropKmh = state.speedBeforeDropKmh,
            speedAfterDropKmh = state.speedAfterDropKmh,
            latitude = state.latitude,
            longitude = state.longitude,
            triggeredAtEpochMs = nowMs,
        )
        state = state.copy(
            status = TimerStatus.SOS_SENT,
            deadlineEpochMs = 0L,
            sosSentForJourney = true,
            triggerSource = TriggerSource.AUTO_TIMER_EXPIRED,
        )
        store.save(state)
        return TimerTickResult.SosTriggered(event)
    }

    /**
     * Triggers an immediate manual SOS without waiting for the countdown.
     * Enforces at most one SOS per journey.
     */
    fun triggerManualSos(
        journeyId: String,
        latitude: Double,
        longitude: Double,
        currentSpeedKmh: Double = 0.0,
        nowMs: Long = clockMs(),
    ): ManualSosResult {
        if (state.journeyId == journeyId && state.sosSentForJourney) {
            return ManualSosResult.BlockedSosAlreadySent
        }

        val event = SosEvent.Trigger(
            journeyId = journeyId,
            triggerSource = TriggerSource.MANUAL_SOS,
            speedBeforeDropKmh = state.speedBeforeDropKmh.takeIf { it > 0.0 } ?: currentSpeedKmh,
            speedAfterDropKmh = currentSpeedKmh,
            latitude = latitude,
            longitude = longitude,
            triggeredAtEpochMs = nowMs,
        )
        state = PersistedSafetyTimerState(
            journeyId = journeyId,
            status = TimerStatus.SOS_SENT,
            deadlineEpochMs = 0L,
            extensionsUsed = 0,
            sosSentForJourney = true,
            speedBeforeDropKmh = event.speedBeforeDropKmh,
            speedAfterDropKmh = event.speedAfterDropKmh,
            latitude = latitude,
            longitude = longitude,
            triggerSource = TriggerSource.MANUAL_SOS,
        )
        store.save(state)
        return ManualSosResult.SosTriggered(event)
    }

    /**
     * Evaluates persisted timer state after process or service restart:
     * - Before deadline: resume the countdown.
     * - Within 120 s after deadline: send SOS once (if not already sent for this journey).
     * - More than 120 s after deadline: mark EXPIRED and send nothing.
     */
    fun restoreOnRestart(nowMs: Long = clockMs()): RestartRecoveryResult {
        val loaded = store.load() ?: return RestartRecoveryResult.NothingToRestore
        state = loaded

        if (state.status != TimerStatus.COUNTDOWN_ACTIVE) {
            return RestartRecoveryResult.NothingToRestore
        }

        val remaining = state.deadlineEpochMs - nowMs
        if (remaining > 0L) {
            return RestartRecoveryResult.Resumed(
                remainingMs = remaining,
                deadlineEpochMs = state.deadlineEpochMs,
                extensionsUsed = state.extensionsUsed,
            )
        }

        val overdueMs = nowMs - state.deadlineEpochMs
        if (overdueMs <= config.restartGraceWindowMs && !state.sosSentForJourney) {
            val event = SosEvent.Trigger(
                journeyId = state.journeyId,
                triggerSource = TriggerSource.AUTO_TIMER_EXPIRED,
                speedBeforeDropKmh = state.speedBeforeDropKmh,
                speedAfterDropKmh = state.speedAfterDropKmh,
                latitude = state.latitude,
                longitude = state.longitude,
                triggeredAtEpochMs = nowMs,
            )
            state = state.copy(
                status = TimerStatus.SOS_SENT,
                deadlineEpochMs = 0L,
                sosSentForJourney = true,
                triggerSource = TriggerSource.AUTO_TIMER_EXPIRED,
            )
            store.save(state)
            return RestartRecoveryResult.TriggerSosWithinGrace(event)
        }

        state = state.copy(
            status = TimerStatus.EXPIRED,
            deadlineEpochMs = 0L,
        )
        store.save(state)
        return RestartRecoveryResult.ExpiredNoSos
    }
}
