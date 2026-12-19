package com.evati.part2.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.evati.part2.contract.DriverAlertContextProvider
import com.evati.part2.contract.EmergencyDispatchRequest
import com.evati.part2.contract.JourneyTelemetryBridge
import com.evati.part2.contract.SafetyState
import com.evati.part2.contract.SosDispatchListener
import com.evati.part2.contract.buildEmergencyDispatchRequest
import com.evati.part2.detection.CrashDetectionConfig
import com.evati.part2.detection.DetectionResult
import com.evati.part2.detection.ExtendTimerResult
import com.evati.part2.detection.LocationFix
import com.evati.part2.detection.ManualSosResult
import com.evati.part2.detection.RestartRecoveryResult
import com.evati.part2.detection.SafetyTimerManager
import com.evati.part2.detection.SosEvent
import com.evati.part2.detection.SpeedDropDetector
import com.evati.part2.detection.StartCountdownResult
import com.evati.part2.detection.TimerTickResult
import com.evati.part2.permissions.LocationPermissionHelper
import com.evati.part2.ui.JourneyTelemetryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping GPS/speed monitoring, crash detection, and the 30 s safety
 * countdown running continuously while Journey Mode is active.
 */
class JourneyMonitoringService : Service(), JourneyTelemetryBridge {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val config = CrashDetectionConfig()

    private lateinit var locationUpdatesManager: LocationUpdatesManager
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var alarmScheduler: SafetyTimerAlarmScheduler
    private lateinit var timerManager: SafetyTimerManager
    private val speedDropDetector = SpeedDropDetector(config)

    private var countdownJob: Job? = null
    private var activeJourneyId: String = ""
    private var activeDriverUid: String = ""
    private var lastLat: Double = 0.0
    private var lastLng: Double = 0.0
    private var lastSpeedKmh: Double = 0.0

    override val currentSpeedKmh: StateFlow<Double> get() = _currentSpeedKmh.asStateFlow()
    override val isBackgroundServiceRunning: StateFlow<Boolean>
        get() = _isBackgroundServiceRunning.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        locationUpdatesManager = LocationUpdatesManager(this)
        notificationHelper = NotificationHelper(this)
        notificationHelper.ensureChannels()
        alarmScheduler = SafetyTimerAlarmScheduler(this)
        timerManager = SafetyTimerManager(
            config = config,
            store = SharedPrefsSafetyTimerStore(this)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()

        when (intent?.action) {
            ACTION_START_JOURNEY -> {
                activeJourneyId = intent.getStringExtra(EXTRA_JOURNEY_ID).orEmpty()
                    .ifEmpty { "journey_${System.currentTimeMillis()}" }
                activeDriverUid = intent.getStringExtra(EXTRA_DRIVER_UID).orEmpty()
                timerManager.beginJourney(activeJourneyId)
                speedDropDetector.reset()
                startLocationMonitoring()
                handleRestartRecovery()
            }

            ACTION_STOP_JOURNEY -> {
                if (!timerManager.stopJourney()) {
                    _telemetryState.update {
                        it.copy(lastErrorMessage = "Cannot stop journey during an active safety countdown.")
                    }
                    return START_STICKY
                }
                stopJourneyMonitoring()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CHECK_TIMER_DEADLINE -> handleTimerTick()
            ACTION_MARK_SAFE -> handleMarkSafe()
            ACTION_EXTEND_TIMER -> handleExtendTimer()
            ACTION_MANUAL_SOS -> handleManualSos()
            null -> {
                // Process recreated by START_STICKY: recover persisted countdown state.
                if (LocationPermissionHelper.hasLocationForegroundPermission(this)) {
                    startLocationMonitoring()
                }
                handleRestartRecovery()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        countdownJob?.cancel()
        locationUpdatesManager.stopUpdates()
        _isBackgroundServiceRunning.value = false
        _telemetryState.update { it.copy(isServiceRunning = false) }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureForeground() {
        val notification = notificationHelper.buildMonitoringNotification(lastSpeedKmh)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.NOTIFICATION_MONITORING_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NotificationHelper.NOTIFICATION_MONITORING_ID, notification)
        }
        _isBackgroundServiceRunning.value = true
        _telemetryState.update {
            it.copy(
                isServiceRunning = true,
                safetyState = if (it.safetyState == SafetyState.IDLE) {
                    SafetyState.JOURNEY_ACTIVE
                } else {
                    it.safetyState
                }
            )
        }
    }

    private fun startLocationMonitoring() {
        if (!LocationPermissionHelper.hasLocationForegroundPermission(this)) {
            _telemetryState.update { it.copy(lastErrorMessage = "Location permission missing.") }
            return
        }
        locationUpdatesManager.startUpdates(::onLocationFix)
    }

    private fun onLocationFix(fix: LocationFix) {
        lastLat = fix.latitude
        lastLng = fix.longitude
        lastSpeedKmh = fix.speedKmh
        _currentSpeedKmh.value = fix.speedKmh

        _telemetryState.update {
            it.copy(
                journeyId = activeJourneyId.ifEmpty { it.journeyId },
                currentSpeedKmh = fix.speedKmh,
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracyMeters,
                lastFixTimestampMs = fix.timestampMs,
                lastErrorMessage = null
            )
        }
        notificationHelper.showMonitoringNotification(fix.speedKmh)

        val tickResult = timerManager.onSpeedUpdate(
            speedKmh = fix.speedKmh,
            accuracyMeters = fix.accuracyMeters,
            nowMs = fix.timestampMs
        )
        when (tickResult) {
            is TimerTickResult.CancelledByRecovery -> {
                clearCountdownUiAndAlarm(SafetyState.JOURNEY_ACTIVE)
                return
            }
            is TimerTickResult.SosTriggered -> {
                dispatchSos(tickResult.event)
                return
            }
            else -> Unit
        }

        when (val detection = speedDropDetector.onLocationFix(fix)) {
            is DetectionResult.CrashDetected -> {
                val startResult = timerManager.startCountdown(
                    journeyId = activeJourneyId.ifEmpty { timerManager.currentState.journeyId },
                    speedBeforeDropKmh = detection.speedBeforeDropKmh,
                    speedAfterDropKmh = detection.speedAfterDropKmh,
                    latitude = detection.latitude,
                    longitude = detection.longitude,
                    nowMs = detection.timestampMs
                )
                if (startResult is StartCountdownResult.Started) {
                    onCountdownStarted(startResult.deadlineEpochMs, startResult.remainingMs)
                }
            }
            else -> Unit
        }
    }

    private fun handleRestartRecovery() {
        when (val outcome = timerManager.restoreOnRestart()) {
            is RestartRecoveryResult.Resumed -> {
                activeJourneyId = timerManager.currentState.journeyId
                onCountdownStarted(outcome.deadlineEpochMs, outcome.remainingMs)
            }
            is RestartRecoveryResult.TriggerSosWithinGrace -> {
                activeJourneyId = outcome.event.journeyId
                dispatchSos(outcome.event)
            }
            is RestartRecoveryResult.ExpiredNoSos -> {
                clearCountdownUiAndAlarm(SafetyState.JOURNEY_ACTIVE)
            }
            is RestartRecoveryResult.NothingToRestore -> Unit
        }
    }

    private fun onCountdownStarted(deadlineEpochMs: Long, remainingMs: Long) {
        alarmScheduler.scheduleDeadline(deadlineEpochMs)
        val remainingSec = (remainingMs + 999L) / 1_000L
        val used = timerManager.currentState.extensionsUsed
        val remainingExt = (config.maxExtensions - used).coerceAtLeast(0)
        notificationHelper.showSafetyCheckNotification(remainingSec, remainingExt)
        _telemetryState.update {
            it.copy(
                safetyState = SafetyState.TIMER_COUNTDOWN,
                countdownRemainingSeconds = remainingSec,
                extensionsUsed = used,
                maxExtensions = config.maxExtensions
            )
        }
        startCountdownTicker()
    }

    private fun startCountdownTicker() {
        countdownJob?.cancel()
        countdownJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                val shouldContinue = handleTimerTick()
                if (!shouldContinue) break
            }
        }
    }

    private fun handleTimerTick(): Boolean {
        return when (val result = timerManager.tick()) {
            is TimerTickResult.Counting -> {
                val sec = (result.remainingMs + 999L) / 1_000L
                val remainingExt = (config.maxExtensions - result.extensionsUsed).coerceAtLeast(0)
                notificationHelper.showSafetyCheckNotification(sec, remainingExt)
                _telemetryState.update {
                    it.copy(
                        safetyState = SafetyState.TIMER_COUNTDOWN,
                        countdownRemainingSeconds = sec,
                        extensionsUsed = result.extensionsUsed
                    )
                }
                true
            }
            is TimerTickResult.SosTriggered -> {
                dispatchSos(result.event)
                false
            }
            is TimerTickResult.BlockedSosAlreadySent -> {
                clearCountdownUiAndAlarm(SafetyState.SOS_DISPATCHED)
                false
            }
            else -> false
        }
    }

    private fun handleMarkSafe() {
        if (timerManager.cancelAsSafe()) {
            clearCountdownUiAndAlarm(SafetyState.JOURNEY_ACTIVE)
        }
    }

    private fun handleExtendTimer() {
        when (val result = timerManager.extendTimer()) {
            is ExtendTimerResult.Extended -> {
                alarmScheduler.scheduleDeadline(result.newDeadlineEpochMs)
                val sec = (result.remainingMs + 999L) / 1_000L
                val remainingExt = (config.maxExtensions - result.extensionsUsed).coerceAtLeast(0)
                notificationHelper.showSafetyCheckNotification(sec, remainingExt)
                _telemetryState.update {
                    it.copy(
                        safetyState = SafetyState.TIMER_COUNTDOWN,
                        countdownRemainingSeconds = sec,
                        extensionsUsed = result.extensionsUsed
                    )
                }
            }
            is ExtendTimerResult.LimitReached -> {
                _telemetryState.update {
                    it.copy(lastErrorMessage = "Maximum timer extensions (${config.maxExtensions}) reached.")
                }
            }
            is ExtendTimerResult.NotActive -> Unit
        }
    }

    private fun handleManualSos() {
        val journeyId = activeJourneyId.ifEmpty { timerManager.currentState.journeyId }
        when (val result = timerManager.triggerManualSos(
            journeyId = journeyId,
            latitude = lastLat,
            longitude = lastLng,
            currentSpeedKmh = lastSpeedKmh
        )) {
            is ManualSosResult.SosTriggered -> dispatchSos(result.event)
            is ManualSosResult.BlockedSosAlreadySent -> Unit
        }
    }

    private fun dispatchSos(event: SosEvent.Trigger) {
        countdownJob?.cancel()
        alarmScheduler.cancelDeadline()
        notificationHelper.cancelSafetyCheckNotification()

        _telemetryState.update {
            it.copy(
                safetyState = SafetyState.SOS_DISPATCHED,
                countdownRemainingSeconds = 0L,
                sosTriggered = true,
                lastSosTriggerSource = event.triggerSource
            )
        }

        val request: EmergencyDispatchRequest = buildEmergencyDispatchRequest(
            driver = driverContextProvider?.getActiveDriverProfile(),
            vehicle = driverContextProvider?.getActiveVehicle(),
            triggerSource = event.triggerSource,
            speedBeforeDropKmh = event.speedBeforeDropKmh,
            speedAfterDropKmh = event.speedAfterDropKmh,
            latitude = event.latitude,
            longitude = event.longitude,
            fallbackDriverUid = activeDriverUid
        )

        val listener = sosDispatchListener
        if (listener != null) {
            serviceScope.launch(Dispatchers.IO) {
                listener.onSosTriggered(request).onFailure { err ->
                    _telemetryState.update {
                        it.copy(lastErrorMessage = err.message ?: "SOS dispatch failed.")
                    }
                }
            }
        }
    }

    private fun clearCountdownUiAndAlarm(nextState: SafetyState) {
        countdownJob?.cancel()
        alarmScheduler.cancelDeadline()
        notificationHelper.cancelSafetyCheckNotification()
        _telemetryState.update {
            it.copy(
                safetyState = nextState,
                countdownRemainingSeconds = 0L,
                extensionsUsed = 0
            )
        }
    }

    private fun stopJourneyMonitoring() {
        countdownJob?.cancel()
        alarmScheduler.cancelDeadline()
        locationUpdatesManager.stopUpdates()
        notificationHelper.cancelSafetyCheckNotification()
        _currentSpeedKmh.value = 0.0
        _isBackgroundServiceRunning.value = false
        _telemetryState.update {
            it.copy(
                isServiceRunning = false,
                safetyState = SafetyState.IDLE,
                countdownRemainingSeconds = 0L
            )
        }
    }

    companion object {
        const val ACTION_START_JOURNEY = "com.evati.part2.service.START_JOURNEY"
        const val ACTION_STOP_JOURNEY = "com.evati.part2.service.STOP_JOURNEY"
        const val ACTION_CHECK_TIMER_DEADLINE = "com.evati.part2.service.CHECK_TIMER_DEADLINE"
        const val ACTION_MARK_SAFE = "com.evati.part2.service.MARK_SAFE"
        const val ACTION_EXTEND_TIMER = "com.evati.part2.service.EXTEND_TIMER"
        const val ACTION_MANUAL_SOS = "com.evati.part2.service.MANUAL_SOS"

        const val EXTRA_JOURNEY_ID = "extra_journey_id"
        const val EXTRA_DRIVER_UID = "extra_driver_uid"

        private val _telemetryState = MutableStateFlow(JourneyTelemetryState())
        val telemetryState: StateFlow<JourneyTelemetryState> = _telemetryState.asStateFlow()

        private val _currentSpeedKmh = MutableStateFlow(0.0)
        private val _isBackgroundServiceRunning = MutableStateFlow(false)

        /** Optional merge hooks injected by Part 1 and Part 3 at app integration time. */
        @Volatile
        var driverContextProvider: DriverAlertContextProvider? = null

        @Volatile
        var sosDispatchListener: SosDispatchListener? = null

        fun startJourney(context: Context, journeyId: String, driverUid: String = "") {
            val intent = Intent(context, JourneyMonitoringService::class.java).apply {
                action = ACTION_START_JOURNEY
                putExtra(EXTRA_JOURNEY_ID, journeyId)
                putExtra(EXTRA_DRIVER_UID, driverUid)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopJourney(context: Context) {
            val intent = Intent(context, JourneyMonitoringService::class.java).apply {
                action = ACTION_STOP_JOURNEY
            }
            context.startService(intent)
        }
    }
}
