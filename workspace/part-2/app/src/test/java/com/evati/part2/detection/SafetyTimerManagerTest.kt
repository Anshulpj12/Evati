package com.evati.part2.detection

import com.evati.part2.contract.TriggerSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyTimerManagerTest {

    @Test
    fun startCountdown_refusedWhenNotMonitoring() {
        val store = InMemorySafetyTimerStore()
        val manager = SafetyTimerManager(store = store)

        // Fresh manager is IDLE, not MONITORING.
        val result = manager.startCountdown("j1", 80.0, 5.0, 28.6, 77.2, nowMs = 1_000L)
        assertEquals(StartCountdownResult.NotMonitoring, result)

        // Entering MONITORING for j1 allows countdown only for j1.
        manager.beginJourney("j1")
        assertEquals(
            StartCountdownResult.NotMonitoring,
            manager.startCountdown("j2", 80.0, 5.0, 28.6, 77.2, nowMs = 1_000L)
        )
        assertTrue(
            manager.startCountdown("j1", 80.0, 5.0, 28.6, 77.2, nowMs = 1_000L)
                is StartCountdownResult.Started
        )
    }

    @Test
    fun stopJourney_refusedDuringCountdownAndAllowedWhenMonitoring() {
        val store = InMemorySafetyTimerStore()
        val manager = SafetyTimerManager(store = store)
        manager.beginJourney("j1")
        manager.startCountdown("j1", 80.0, 5.0, 28.6, 77.2, nowMs = 1_000L)

        // Must refuse stopping while countdown is active.
        assertFalse(manager.stopJourney())
        assertEquals(TimerStatus.COUNTDOWN_ACTIVE, manager.currentState.status)

        // Once driver cancels countdown, stopping is allowed.
        assertTrue(manager.cancelAsSafe())
        assertEquals(TimerStatus.MONITORING, manager.currentState.status)
        assertTrue(manager.stopJourney())
        assertEquals(TimerStatus.IDLE, manager.currentState.status)
    }

    @Test
    fun countdown_triggersAutoSosAfter30Seconds() {
        val store = InMemorySafetyTimerStore()
        var now = 1_000L
        val manager = SafetyTimerManager(store = store, clockMs = { now })
        manager.beginJourney("j1")

        val started = manager.startCountdown("j1", 80.0, 5.0, 28.6, 77.2, now)
        assertTrue(started is StartCountdownResult.Started)
        started as StartCountdownResult.Started
        assertEquals(31_000L, started.deadlineEpochMs)

        now = 20_000L
        val mid = manager.tick(now)
        assertTrue(mid is TimerTickResult.Counting)
        assertEquals(11_000L, (mid as TimerTickResult.Counting).remainingMs)

        now = 31_000L
        val expired = manager.tick(now)
        assertTrue(expired is TimerTickResult.SosTriggered)
        val event = (expired as TimerTickResult.SosTriggered).event
        assertEquals(TriggerSource.AUTO_TIMER_EXPIRED, event.triggerSource)
        assertEquals("j1", event.journeyId)
    }

    @Test
    fun extendTimer_allowsPlus60SecondsUpToThreeTimes() {
        val store = InMemorySafetyTimerStore()
        var now = 0L
        val manager = SafetyTimerManager(store = store, clockMs = { now })
        manager.beginJourney("j1")
        manager.startCountdown("j1", 80.0, 0.0, 28.6, 77.2, now)

        val ext1 = manager.extendTimer(now)
        assertTrue(ext1 is ExtendTimerResult.Extended)
        assertEquals(90_000L, (ext1 as ExtendTimerResult.Extended).newDeadlineEpochMs)
        assertEquals(1, ext1.extensionsUsed)

        val ext2 = manager.extendTimer(now)
        assertTrue(ext2 is ExtendTimerResult.Extended)
        assertEquals(150_000L, (ext2 as ExtendTimerResult.Extended).newDeadlineEpochMs)
        assertEquals(2, ext2.extensionsUsed)

        val ext3 = manager.extendTimer(now)
        assertTrue(ext3 is ExtendTimerResult.Extended)
        assertEquals(210_000L, (ext3 as ExtendTimerResult.Extended).newDeadlineEpochMs)
        assertEquals(3, ext3.extensionsUsed)

        val ext4 = manager.extendTimer(now)
        assertEquals(ExtendTimerResult.LimitReached, ext4)
    }

    @Test
    fun recoverySpeed_autoCancelsCountdownAndIgnoresInaccurateFix() {
        val store = InMemorySafetyTimerStore()
        val manager = SafetyTimerManager(store = store)
        manager.beginJourney("j1")
        manager.startCountdown("j1", 80.0, 5.0, 28.6, 77.2, nowMs = 0L)

        // Inaccurate high-speed fix (> 25 m) must NOT cancel the countdown.
        val ignored = manager.onSpeedUpdate(speedKmh = 60.0, accuracyMeters = 40f, nowMs = 5_000L)
        assertTrue(ignored is TimerTickResult.Counting)

        // Accurate recovery fix cancels cleanly and returns to MONITORING.
        val cancelled = manager.onSpeedUpdate(speedKmh = 30.0, accuracyMeters = 10f, nowMs = 8_000L)
        assertEquals(TimerTickResult.CancelledByRecovery, cancelled)
        assertEquals(TimerStatus.MONITORING, manager.currentState.status)
    }

    @Test
    fun imSafe_cancelsCountdownWithoutSendingSos() {
        val store = InMemorySafetyTimerStore()
        val manager = SafetyTimerManager(store = store)
        manager.beginJourney("j1")
        manager.startCountdown("j1", 80.0, 5.0, 28.6, 77.2, nowMs = 0L)

        assertTrue(manager.cancelAsSafe())
        assertEquals(TimerStatus.MONITORING, manager.currentState.status)
        assertEquals(TimerTickResult.Inactive, manager.tick(60_000L))
    }

    @Test
    fun restartBeforeDeadline_resumesCountdown() {
        val store = InMemorySafetyTimerStore()
        val first = SafetyTimerManager(store = store)
        first.beginJourney("j1")
        first.startCountdown("j1", 80.0, 4.0, 28.6, 77.2, nowMs = 1_000L) // deadline = 31_000

        val restarted = SafetyTimerManager(store = store)
        val outcome = restarted.restoreOnRestart(nowMs = 15_000L)
        assertTrue(outcome is RestartRecoveryResult.Resumed)
        outcome as RestartRecoveryResult.Resumed
        assertEquals(16_000L, outcome.remainingMs)
        assertEquals(31_000L, outcome.deadlineEpochMs)
    }

    @Test
    fun restartWithin120sGrace_sendsSosOnce() {
        val store = InMemorySafetyTimerStore()
        val first = SafetyTimerManager(store = store)
        first.beginJourney("j1")
        first.startCountdown("j1", 85.0, 0.0, 28.6, 77.2, nowMs = 1_000L) // deadline = 31_000

        val restarted = SafetyTimerManager(store = store)
        val outcome = restarted.restoreOnRestart(nowMs = 151_000L) // exactly 120 s overdue
        assertTrue(outcome is RestartRecoveryResult.TriggerSosWithinGrace)
        val event = (outcome as RestartRecoveryResult.TriggerSosWithinGrace).event
        assertEquals(TriggerSource.AUTO_TIMER_EXPIRED, event.triggerSource)

        // Second restart and manual SOS after dispatch must send nothing more.
        assertEquals(RestartRecoveryResult.NothingToRestore, restarted.restoreOnRestart(nowMs = 152_000L))
        assertEquals(
            ManualSosResult.BlockedSosAlreadySent,
            restarted.triggerManualSos("j1", 28.6, 77.2, currentSpeedKmh = 0.0, nowMs = 153_000L)
        )
    }

    @Test
    fun restartAfter120sGrace_marksExpiredAndSendsNothing() {
        val store = InMemorySafetyTimerStore()
        val first = SafetyTimerManager(store = store)
        first.beginJourney("j1")
        first.startCountdown("j1", 85.0, 0.0, 28.6, 77.2, nowMs = 1_000L) // deadline = 31_000

        val restarted = SafetyTimerManager(store = store)
        val outcome = restarted.restoreOnRestart(nowMs = 151_001L) // 120.001 s overdue
        assertEquals(RestartRecoveryResult.ExpiredNoSos, outcome)
        assertEquals(TimerStatus.EXPIRED, restarted.currentState.status)
        assertEquals(false, restarted.currentState.sosSentForJourney)
    }

    @Test
    fun atMostOneSosPerJourney_enforcedAcrossAutoAndManual() {
        val store = InMemorySafetyTimerStore()
        val manager = SafetyTimerManager(store = store)
        manager.beginJourney("j1")

        val manual = manager.triggerManualSos("j1", 28.6, 77.2, currentSpeedKmh = 40.0, nowMs = 1_000L)
        assertTrue(manual is ManualSosResult.SosTriggered)
        assertEquals(TriggerSource.MANUAL_SOS, (manual as ManualSosResult.SosTriggered).event.triggerSource)

        // Another manual SOS or auto countdown for same journey is blocked.
        assertEquals(
            ManualSosResult.BlockedSosAlreadySent,
            manager.triggerManualSos("j1", 28.6, 77.2, currentSpeedKmh = 0.0, nowMs = 2_000L)
        )
        assertEquals(
            StartCountdownResult.BlockedSosAlreadySent,
            manager.startCountdown("j1", 80.0, 0.0, 28.6, 77.2, nowMs = 3_000L)
        )

        // A brand-new journey resets the per-journey SOS guard.
        manager.beginJourney("j2")
        val next = manager.startCountdown("j2", 80.0, 0.0, 28.6, 77.2, nowMs = 4_000L)
        assertTrue(next is StartCountdownResult.Started)
    }
}
