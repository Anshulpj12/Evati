package com.evati.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.evati.contract.DriverAlertContextProvider
import com.evati.contract.EmergencyDispatchRequest
import com.evati.contract.JourneyHistorySink
import com.evati.contract.JourneyTelemetryBridge
import com.evati.contract.JourneyTelemetrySnapshot
import com.evati.contract.SosDispatchListener
import com.evati.contract.UserLocationSyncGateway
import com.evati.contract.buildEmergencyDispatchRequest
import com.evati.detection.CrashDetectionConfig
import com.evati.detection.DetectionResult
import com.evati.detection.ExtendTimerResult
import com.evati.detection.LocationFix
import com.evati.detection.ManualSosResult
import com.evati.detection.RestartRecoveryResult
import com.evati.detection.SafetyTimerManager
import com.evati.detection.SosEvent
import com.evati.detection.SpeedDropDetector
import com.evati.detection.StartCountdownResult
import com.evati.detection.TimerStatus
import com.evati.detection.TimerTickResult
import com.evati.model.DriverProfile
import com.evati.model.JourneyOutcome
import com.evati.model.JourneyRecord
import com.evati.model.SafetyState
import com.evati.model.Vehicle
import com.evati.permissions.LocationPermissionHelper
import com.evati.ui.JourneyTelemetryState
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
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Foreground Service keeping GPS/speed monitoring, crash detection, trip accumulation,
 * live location sync, and the 30 s safety countdown running continuously while Journey Mode is active.
 */
class JourneyMonitoringService : Service(), JourneyTelemetryBridge {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val config = CrashDetectionConfig()

    private lateinit var locationUpdatesManager: LocationUpdatesManager
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var alarmScheduler: SafetyTimerAlarmScheduler
    private lateinit var timerStore: SharedPrefsSafetyTimerStore
    private lateinit var timerManager: SafetyTimerManager
    private val speedDropDetector = SpeedDropDetector(config)

    private var countdownJob: Job? = null
    private var activeJourneyId: String = ""
    private var activeDriverUid: String = ""
    private var cachedDriverProfile: DriverProfile? = null
    private var cachedVehicle: Vehicle? = null

    private var journeyStartedAtMs: Long = 0L
    private var hasStartFix: Boolean = false
    private var startLat: Double = 0.0
    private var startLng: Double = 0.0
    private var lastLat: Double = 0.0
    private var lastLng: Double = 0.0
    private var lastSpeedKmh: Double = 0.0
    private var totalDistanceKm: Double = 0.0
    private var maxSpeedKmh: Double = 0.0
    private var speedSumKmh: Double = 0.0
    private var speedSampleCount: Int = 0

    private var lastSyncedAtMs: Long = 0L
    private var lastSyncedLat: Double = 0.0
    private var lastSyncedLng: Double = 0.0

    override val currentSpeedKmh: StateFlow<Double> get() = _currentSpeedKmh.asStateFlow()
    override val isBackgroundServiceRunning: StateFlow<Boolean>
        get() = _isBackgroundServiceRunning.asStateFlow()
    override val telemetrySnapshot: StateFlow<JourneyTelemetrySnapshot>
        get() = Companion.telemetrySnapshot

    override fun onCreate() {
        super.onCreate()
        locationUpdatesManager = LocationUpdatesManager(this)
        notificationHelper = NotificationHelper(this)
        notificationHelper.ensureChannels()
        alarmScheduler = SafetyTimerAlarmScheduler(this)
        timerStore = SharedPrefsSafetyTimerStore(this)
        timerManager = SafetyTimerManager(
            config = config,
            store = timerStore,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_JOURNEY -> {
                ensureForeground()
                activeJourneyId = intent.getStringExtra(EXTRA_JOURNEY_ID).orEmpty()
                    .ifEmpty { "journey_${System.currentTimeMillis()}" }
                activeDriverUid = intent.getStringExtra(EXTRA_DRIVER_UID).orEmpty()
                val explicitVehicleId = intent.getStringExtra(EXTRA_VEHICLE_ID).orEmpty()

                refreshDriverContextSnapshot(explicitVehicleId)
                resetTripAccumulators(startedAtMs = System.currentTimeMillis())
                resetTelemetryForNewJourney(activeJourneyId)
                persistJourneyContext()

                timerManager.beginJourney(activeJourneyId)
                speedDropDetector.reset()
                startLocationMonitoring()
                handleRestartRecovery()
            }

            ACTION_STOP_JOURNEY -> {
                if (!timerManager.stopJourney()) {
                    updateTelemetry {
                        it.copy(lastErrorMessage = "Cannot stop journey during an active safety countdown.")
                    }
                    return START_STICKY
                }
                persistCompletedJourneyRecord()
                syncInactiveLocationOnStop()
                stopJourneyMonitoring()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CHECK_TIMER_DEADLINE -> {
                ensureForeground()
                handleTimerTick()
            }

            ACTION_MARK_SAFE -> {
                ensureForeground()
                handleMarkSafe()
            }

            ACTION_EXTEND_TIMER -> {
                ensureForeground()
                handleExtendTimer()
            }

            ACTION_MANUAL_SOS -> {
                ensureForeground()
                handleManualSos()
            }

            null -> {
                // Process recreated by START_STICKY: recover persisted journey & timer context.
                if (timerManager.currentState.status == TimerStatus.IDLE) {
                    stopJourneyMonitoring()
                    stopSelf()
                    return START_NOT_STICKY
                }
                restorePersistedJourneyContext()
                ensureForeground()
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
        updateTelemetry { it.copy(isServiceRunning = false) }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureForeground() {
        val notification = notificationHelper.buildMonitoringNotification(lastSpeedKmh)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.NOTIFICATION_MONITORING_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NotificationHelper.NOTIFICATION_MONITORING_ID, notification)
        }
        _isBackgroundServiceRunning.value = true
        updateTelemetry {
            it.copy(
                isServiceRunning = true,
                safetyState = if (it.safetyState == SafetyState.IDLE &&
                    timerManager.currentState.status != TimerStatus.IDLE
                ) {
                    SafetyState.JOURNEY_ACTIVE
                } else {
                    it.safetyState
                },
            )
        }
    }

    private fun startLocationMonitoring() {
        if (!LocationPermissionHelper.hasLocationForegroundPermission(this)) {
            updateTelemetry { it.copy(lastErrorMessage = "Location permission missing.") }
            return
        }
        locationUpdatesManager.startUpdates(::onLocationFix)
    }

    private fun onLocationFix(fix: LocationFix) {
        if (!hasStartFix) {
            hasStartFix = true
            startLat = fix.latitude
            startLng = fix.longitude
        } else if (fix.accuracyMeters <= MAX_DISTANCE_ACCURACY_METERS) {
            val segmentKm = haversineDistanceKm(lastLat, lastLng, fix.latitude, fix.longitude)
            if (segmentKm in 0.0..MAX_SEGMENT_JUMP_KM) {
                totalDistanceKm += segmentKm
            }
        }

        lastLat = fix.latitude
        lastLng = fix.longitude
        lastSpeedKmh = fix.speedKmh
        maxSpeedKmh = maxOf(maxSpeedKmh, fix.speedKmh)
        speedSumKmh += fix.speedKmh
        speedSampleCount += 1

        refreshDriverContextSnapshot()
        persistJourneyContext()

        _currentSpeedKmh.value = fix.speedKmh
        updateTelemetry {
            it.copy(
                journeyId = activeJourneyId.ifEmpty { it.journeyId },
                currentSpeedKmh = fix.speedKmh,
                latitude = fix.latitude,
                longitude = fix.longitude,
                bearingDegrees = fix.bearingDegrees,
                accuracyMeters = fix.accuracyMeters,
                lastFixTimestampMs = fix.timestampMs,
                lastErrorMessage = null,
            )
        }
        notificationHelper.showMonitoringNotification(fix.speedKmh)
        maybeSyncLiveUserLocation(fix)

        val tickResult = timerManager.onSpeedUpdate(
            speedKmh = fix.speedKmh,
            accuracyMeters = fix.accuracyMeters,
            nowMs = fix.timestampMs,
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
                    nowMs = detection.timestampMs,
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
        updateTelemetry {
            it.copy(
                safetyState = SafetyState.TIMER_COUNTDOWN,
                countdownRemainingSeconds = remainingSec,
                extensionsUsed = used,
                maxExtensions = config.maxExtensions,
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
                updateTelemetry {
                    it.copy(
                        safetyState = SafetyState.TIMER_COUNTDOWN,
                        countdownRemainingSeconds = sec,
                        extensionsUsed = result.extensionsUsed,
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
                updateTelemetry {
                    it.copy(
                        safetyState = SafetyState.TIMER_COUNTDOWN,
                        countdownRemainingSeconds = sec,
                        extensionsUsed = result.extensionsUsed,
                    )
                }
            }
            is ExtendTimerResult.LimitReached -> {
                updateTelemetry {
                    it.copy(lastErrorMessage = "Maximum timer extensions (${config.maxExtensions}) reached.")
                }
            }
            is ExtendTimerResult.NotActive -> Unit
        }
    }

    private fun handleManualSos() {
        val wasIdle = timerManager.currentState.status == TimerStatus.IDLE && activeJourneyId.isBlank()
        val persisted = timerStore.loadJourneyContext()
        if (activeDriverUid.isBlank()) {
            activeDriverUid = persisted.activeDriverUid
        }
        refreshDriverContextSnapshot()

        val journeyId = activeJourneyId.ifEmpty {
            timerManager.currentState.journeyId.ifEmpty { "manual_sos_${System.currentTimeMillis()}" }
        }

        serviceScope.launch {
            var lat = lastLat
            var lng = lastLng
            var speedKmh = lastSpeedKmh

            if (lat == 0.0 && lng == 0.0 &&
                LocationPermissionHelper.hasLocationForegroundPermission(this@JourneyMonitoringService)
            ) {
                val singleFix = locationUpdatesManager.getSingleOrLastLocation()
                if (singleFix != null) {
                    lat = singleFix.latitude
                    lng = singleFix.longitude
                    speedKmh = singleFix.speedKmh
                    lastLat = lat
                    lastLng = lng
                    lastSpeedKmh = speedKmh
                }
            }

            when (val result = timerManager.triggerManualSos(
                journeyId = journeyId,
                latitude = lat,
                longitude = lng,
                currentSpeedKmh = speedKmh,
            )) {
                is ManualSosResult.SosTriggered -> dispatchSos(result.event)
                is ManualSosResult.BlockedSosAlreadySent -> Unit
            }

            if (wasIdle) {
                timerManager.stopJourney()
                stopJourneyMonitoring()
                stopSelf()
            }
        }
    }

    private fun dispatchSos(event: SosEvent.Trigger) {
        countdownJob?.cancel()
        alarmScheduler.cancelDeadline()
        notificationHelper.cancelSafetyCheckNotification()

        updateTelemetry {
            it.copy(
                safetyState = SafetyState.SOS_DISPATCHED,
                countdownRemainingSeconds = 0L,
                sosTriggered = true,
                lastSosTriggerSource = event.triggerSource,
            )
        }

        val persisted = timerStore.loadJourneyContext()
        val driver = driverContextProvider?.getActiveDriverProfile()
            ?: cachedDriverProfile
            ?: persisted.toDriverProfileOrNull()
        val vehicle = driverContextProvider?.getActiveVehicle()
            ?: cachedVehicle
            ?: persisted.toVehicleOrNull()
        val fallbackUid = activeDriverUid.ifEmpty { persisted.activeDriverUid }

        val request: EmergencyDispatchRequest = buildEmergencyDispatchRequest(
            driver = driver,
            vehicle = vehicle,
            triggerSource = event.triggerSource,
            speedBeforeDropKmh = event.speedBeforeDropKmh,
            speedAfterDropKmh = event.speedAfterDropKmh,
            latitude = event.latitude,
            longitude = event.longitude,
            fallbackDriverUid = fallbackUid,
        )

        val listener = sosDispatchListener
        if (listener != null) {
            persistenceScope.launch {
                listener.onSosTriggered(request).onFailure { err ->
                    updateTelemetry {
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
        updateTelemetry {
            it.copy(
                safetyState = nextState,
                countdownRemainingSeconds = 0L,
                extensionsUsed = 0,
            )
        }
    }

    private fun stopJourneyMonitoring() {
        countdownJob?.cancel()
        alarmScheduler.cancelDeadline()
        locationUpdatesManager.stopUpdates()
        notificationHelper.cancelSafetyCheckNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }

        activeJourneyId = ""
        resetTripAccumulators(startedAtMs = 0L)
        timerStore.clearTripAccumulators()
        speedDropDetector.reset()

        _currentSpeedKmh.value = 0.0
        _isBackgroundServiceRunning.value = false
        updateTelemetry {
            it.copy(
                journeyId = "",
                isServiceRunning = false,
                safetyState = SafetyState.IDLE,
                currentSpeedKmh = 0.0,
                bearingDegrees = 0f,
                countdownRemainingSeconds = 0L,
                extensionsUsed = 0,
                sosTriggered = false,
                lastSosTriggerSource = null,
                lastErrorMessage = null,
            )
        }
    }

    private fun resetTelemetryForNewJourney(journeyId: String) {
        _currentSpeedKmh.value = 0.0
        updateTelemetry {
            it.copy(
                journeyId = journeyId,
                isServiceRunning = true,
                safetyState = SafetyState.JOURNEY_ACTIVE,
                currentSpeedKmh = 0.0,
                latitude = 0.0,
                longitude = 0.0,
                bearingDegrees = 0f,
                accuracyMeters = 0f,
                lastFixTimestampMs = 0L,
                countdownRemainingSeconds = 0L,
                extensionsUsed = 0,
                sosTriggered = false,
                lastSosTriggerSource = null,
                lastErrorMessage = null,
            )
        }
    }

    private fun resetTripAccumulators(startedAtMs: Long) {
        journeyStartedAtMs = startedAtMs
        hasStartFix = false
        startLat = 0.0
        startLng = 0.0
        lastLat = 0.0
        lastLng = 0.0
        lastSpeedKmh = 0.0
        totalDistanceKm = 0.0
        maxSpeedKmh = 0.0
        speedSumKmh = 0.0
        speedSampleCount = 0
        lastSyncedAtMs = 0L
        lastSyncedLat = 0.0
        lastSyncedLng = 0.0
    }

    private fun refreshDriverContextSnapshot(explicitVehicleId: String = "") {
        driverContextProvider?.getActiveDriverProfile()?.let { profile ->
            cachedDriverProfile = profile
            if (activeDriverUid.isBlank()) {
                activeDriverUid = profile.uid
            }
        }
        driverContextProvider?.getActiveVehicle()?.let { vehicle ->
            cachedVehicle = vehicle
        }
        if (explicitVehicleId.isNotBlank() && cachedVehicle == null) {
            cachedVehicle = Vehicle(vehicleId = explicitVehicleId, driverUid = activeDriverUid)
        }
    }

    private fun persistJourneyContext() {
        val driver = cachedDriverProfile ?: driverContextProvider?.getActiveDriverProfile()
        val vehicle = cachedVehicle ?: driverContextProvider?.getActiveVehicle()
        timerStore.saveJourneyContext(
            PersistedJourneyContext(
                activeJourneyId = activeJourneyId,
                activeDriverUid = activeDriverUid.ifEmpty { driver?.uid.orEmpty() },
                driverName = driver?.fullName.orEmpty(),
                driverPhone = driver?.phoneNumber.orEmpty(),
                emergencyContactPhone = driver?.emergencyContactPhone.orEmpty(),
                bloodGroup = driver?.bloodGroup.orEmpty(),
                vehicleId = vehicle?.vehicleId.orEmpty(),
                vehicleModel = vehicle?.model.orEmpty(),
                vehiclePlate = vehicle?.plateNumber.orEmpty(),
                vehicleType = vehicle?.vehicleType?.name.orEmpty(),
                vehicleColor = vehicle?.color.orEmpty(),
                journeyStartedAtMs = journeyStartedAtMs,
                startLat = startLat,
                startLng = startLng,
                lastLat = lastLat,
                lastLng = lastLng,
                totalDistanceKm = totalDistanceKm,
                maxSpeedKmh = maxSpeedKmh,
                speedSumKmh = speedSumKmh,
                speedSampleCount = speedSampleCount,
            ),
        )
    }

    private fun restorePersistedJourneyContext() {
        val ctx = timerStore.loadJourneyContext()
        val timerState = timerManager.currentState

        activeJourneyId = timerState.journeyId.ifEmpty { ctx.activeJourneyId }
        activeDriverUid = ctx.activeDriverUid
        cachedDriverProfile = driverContextProvider?.getActiveDriverProfile() ?: ctx.toDriverProfileOrNull()
        cachedVehicle = driverContextProvider?.getActiveVehicle() ?: ctx.toVehicleOrNull()

        journeyStartedAtMs = ctx.journeyStartedAtMs
        startLat = ctx.startLat
        startLng = ctx.startLng
        lastLat = ctx.lastLat.takeIf { it != 0.0 } ?: timerState.latitude
        lastLng = ctx.lastLng.takeIf { it != 0.0 } ?: timerState.longitude
        hasStartFix = startLat != 0.0 || startLng != 0.0
        totalDistanceKm = ctx.totalDistanceKm
        maxSpeedKmh = ctx.maxSpeedKmh
        speedSumKmh = ctx.speedSumKmh
        speedSampleCount = ctx.speedSampleCount

        val restoredSafetyState = when (timerState.status) {
            TimerStatus.COUNTDOWN_ACTIVE -> SafetyState.TIMER_COUNTDOWN
            TimerStatus.SOS_SENT -> SafetyState.SOS_DISPATCHED
            TimerStatus.IDLE -> SafetyState.IDLE
            else -> SafetyState.JOURNEY_ACTIVE
        }

        updateTelemetry {
            it.copy(
                journeyId = activeJourneyId,
                safetyState = restoredSafetyState,
                latitude = lastLat,
                longitude = lastLng,
                extensionsUsed = timerState.extensionsUsed,
                sosTriggered = timerState.sosSentForJourney,
                lastSosTriggerSource = timerState.triggerSource,
            )
        }
    }

    private fun persistCompletedJourneyRecord() {
        val sink = journeyHistorySink ?: return
        val persisted = timerStore.loadJourneyContext()
        val journeyId = activeJourneyId.ifEmpty {
            timerManager.currentState.journeyId.ifEmpty { persisted.activeJourneyId }
        }
        val driver = driverContextProvider?.getActiveDriverProfile()
            ?: cachedDriverProfile
            ?: persisted.toDriverProfileOrNull()
        val driverUid = activeDriverUid.ifEmpty { driver?.uid.orEmpty() }
        if (journeyId.isBlank() || driverUid.isBlank()) return

        val vehicle = driverContextProvider?.getActiveVehicle()
            ?: cachedVehicle
            ?: persisted.toVehicleOrNull()
        val vehicleLabel = if (vehicle != null &&
            (vehicle.model.isNotBlank() || vehicle.plateNumber.isNotBlank())
        ) {
            listOf(vehicle.model, vehicle.plateNumber).filter { it.isNotBlank() }.joinToString(" • ")
        } else {
            "Unassigned Vehicle"
        }

        val startedAt = journeyStartedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val endedAt = System.currentTimeMillis()
        val durationMin = maxOf(1L, (endedAt - startedAt) / 60_000L)
        val avgSpeed = if (speedSampleCount > 0) speedSumKmh / speedSampleCount else lastSpeedKmh
        val peakSpeed = maxOf(maxSpeedKmh, lastSpeedKmh)
        val wasSosTriggered = _telemetryState.value.sosTriggered ||
            timerManager.currentState.sosSentForJourney

        val record = JourneyRecord(
            journeyId = journeyId,
            driverUid = driverUid,
            vehicleId = vehicle?.vehicleId.orEmpty(),
            vehicleLabel = vehicleLabel,
            startLocationName = formatCoordinateLabel(startLat, startLng, "Journey Start"),
            startLat = startLat,
            startLng = startLng,
            endLocationName = formatCoordinateLabel(lastLat, lastLng, "Journey End"),
            endLat = lastLat,
            endLng = lastLng,
            startedAtEpochMs = startedAt,
            endedAtEpochMs = endedAt,
            distanceKm = (totalDistanceKm * 100.0).roundToInt() / 100.0,
            durationMinutes = durationMin,
            avgSpeedKmh = (avgSpeed * 10.0).roundToInt() / 10.0,
            maxSpeedKmh = (peakSpeed * 10.0).roundToInt() / 10.0,
            status = if (wasSosTriggered) JourneyOutcome.SOS_TRIGGERED else JourneyOutcome.COMPLETED,
            syncedToCloud = false,
        )

        persistenceScope.launch {
            runCatching { sink.saveCompletedJourney(record) }
        }
    }

    private fun maybeSyncLiveUserLocation(fix: LocationFix) {
        val gateway = userLocationSyncGateway ?: return
        val uid = activeDriverUid.ifEmpty {
            driverContextProvider?.getActiveDriverProfile()?.uid.orEmpty()
        }
        if (uid.isBlank()) return

        val elapsedMs = fix.timestampMs - lastSyncedAtMs
        val movedMeters = if (lastSyncedLat == 0.0 && lastSyncedLng == 0.0) {
            Double.MAX_VALUE
        } else {
            haversineDistanceKm(lastSyncedLat, lastSyncedLng, fix.latitude, fix.longitude) * 1_000.0
        }

        if (lastSyncedAtMs == 0L || elapsedMs >= LOCATION_SYNC_INTERVAL_MS || movedMeters >= LOCATION_SYNC_DISPLACEMENT_METERS) {
            lastSyncedAtMs = fix.timestampMs
            lastSyncedLat = fix.latitude
            lastSyncedLng = fix.longitude
            persistenceScope.launch {
                runCatching {
                    gateway.updateLiveUserLocation(
                        uid = uid,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        isJourneyActive = true,
                    )
                }
            }
        }
    }

    private fun syncInactiveLocationOnStop() {
        val gateway = userLocationSyncGateway ?: return
        val uid = activeDriverUid.ifEmpty {
            driverContextProvider?.getActiveDriverProfile()?.uid.orEmpty()
        }
        if (uid.isBlank()) return

        val lat = lastLat
        val lng = lastLng
        persistenceScope.launch {
            runCatching {
                gateway.updateLiveUserLocation(
                    uid = uid,
                    latitude = lat,
                    longitude = lng,
                    isJourneyActive = false,
                )
            }
        }
    }

    private fun formatCoordinateLabel(lat: Double, lng: Double, fallback: String): String =
        if (lat != 0.0 || lng != 0.0) {
            String.format(Locale.US, "%.4f, %.4f", lat, lng)
        } else {
            fallback
        }

    private fun updateTelemetry(transform: (JourneyTelemetryState) -> JourneyTelemetryState) {
        _telemetryState.update(transform)
        _telemetrySnapshot.value = _telemetryState.value.toSnapshot()
    }

    companion object {
        const val ACTION_START_JOURNEY = "com.evati.service.START_JOURNEY"
        const val ACTION_STOP_JOURNEY = "com.evati.service.STOP_JOURNEY"
        const val ACTION_CHECK_TIMER_DEADLINE = "com.evati.service.CHECK_TIMER_DEADLINE"
        const val ACTION_MARK_SAFE = "com.evati.service.MARK_SAFE"
        const val ACTION_EXTEND_TIMER = "com.evati.service.EXTEND_TIMER"
        const val ACTION_MANUAL_SOS = "com.evati.service.MANUAL_SOS"

        const val EXTRA_JOURNEY_ID = "extra_journey_id"
        const val EXTRA_DRIVER_UID = "extra_driver_uid"
        const val EXTRA_VEHICLE_ID = "extra_vehicle_id"

        private const val EARTH_RADIUS_KM = 6_371.0
        private const val MAX_DISTANCE_ACCURACY_METERS = 50.0f
        private const val MAX_SEGMENT_JUMP_KM = 5.0
        private const val LOCATION_SYNC_INTERVAL_MS = 10_000L
        private const val LOCATION_SYNC_DISPLACEMENT_METERS = 50.0

        private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val _telemetryState = MutableStateFlow(JourneyTelemetryState())
        val telemetryState: StateFlow<JourneyTelemetryState> = _telemetryState.asStateFlow()

        private val _telemetrySnapshot = MutableStateFlow(JourneyTelemetrySnapshot())
        val telemetrySnapshot: StateFlow<JourneyTelemetrySnapshot> = _telemetrySnapshot.asStateFlow()

        private val _currentSpeedKmh = MutableStateFlow(0.0)
        private val _isBackgroundServiceRunning = MutableStateFlow(false)

        /** Integration hooks bound by [com.evati.EvatiApplication]. */
        @Volatile
        var driverContextProvider: DriverAlertContextProvider? = null

        @Volatile
        var sosDispatchListener: SosDispatchListener? = null

        @Volatile
        var journeyHistorySink: JourneyHistorySink? = null

        @Volatile
        var userLocationSyncGateway: UserLocationSyncGateway? = null

        fun startJourney(
            context: Context,
            journeyId: String,
            driverUid: String = "",
            vehicleId: String = "",
        ) {
            val intent = Intent(context, JourneyMonitoringService::class.java).apply {
                action = ACTION_START_JOURNEY
                putExtra(EXTRA_JOURNEY_ID, journeyId)
                putExtra(EXTRA_DRIVER_UID, driverUid)
                putExtra(EXTRA_VEHICLE_ID, vehicleId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopJourney(context: Context) {
            val intent = Intent(context, JourneyMonitoringService::class.java).apply {
                action = ACTION_STOP_JOURNEY
            }
            context.startService(intent)
        }

        internal fun haversineDistanceKm(
            lat1: Double,
            lon1: Double,
            lat2: Double,
            lon2: Double,
        ): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return EARTH_RADIUS_KM * c
        }
    }
}
