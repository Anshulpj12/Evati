package com.evati.service

import android.content.Context
import android.content.SharedPreferences
import com.evati.detection.PersistedSafetyTimerState
import com.evati.detection.SafetyTimerStore
import com.evati.detection.TimerStatus
import com.evati.model.DriverProfile
import com.evati.model.TriggerSource
import com.evati.model.Vehicle
import com.evati.model.VehicleType

/**
 * Persisted driver/vehicle context and trip metric accumulators so a `START_STICKY` service
 * restart can recover complete SOS payload context and compute accurate journey records.
 */
data class PersistedJourneyContext(
    val activeJourneyId: String = "",
    val activeDriverUid: String = "",
    val driverName: String = "",
    val driverPhone: String = "",
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val vehicleId: String = "",
    val vehicleModel: String = "",
    val vehiclePlate: String = "",
    val vehicleType: String = "",
    val vehicleColor: String = "",
    val journeyStartedAtMs: Long = 0L,
    val startLat: Double = 0.0,
    val startLng: Double = 0.0,
    val lastLat: Double = 0.0,
    val lastLng: Double = 0.0,
    val totalDistanceKm: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val speedSumKmh: Double = 0.0,
    val speedSampleCount: Int = 0,
) {
    fun toDriverProfileOrNull(): DriverProfile? {
        if (activeDriverUid.isBlank() && driverName.isBlank() && driverPhone.isBlank()) return null
        return DriverProfile(
            uid = activeDriverUid,
            fullName = driverName,
            phoneNumber = driverPhone,
            emergencyContactPhone = emergencyContactPhone,
            bloodGroup = bloodGroup,
            activeVehicleId = vehicleId,
        )
    }

    fun toVehicleOrNull(): Vehicle? {
        if (vehicleId.isBlank() && vehicleModel.isBlank() && vehiclePlate.isBlank()) return null
        val type = VehicleType.entries.firstOrNull { it.name == vehicleType } ?: VehicleType.CAR
        return Vehicle(
            vehicleId = vehicleId,
            driverUid = activeDriverUid,
            model = vehicleModel,
            plateNumber = vehiclePlate,
            vehicleType = type,
            color = vehicleColor,
            isActive = true,
        )
    }
}

/**
 * SharedPreferences-backed implementation of [SafetyTimerStore] so countdown deadlines,
 * extension counts, SOS-sent flags, active driver/vehicle snapshots, and trip accumulators
 * survive process death and restarts.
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
            triggerSource = triggerSource,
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

    fun loadJourneyContext(): PersistedJourneyContext = PersistedJourneyContext(
        activeJourneyId = prefs.getString(KEY_CTX_JOURNEY_ID, "").orEmpty(),
        activeDriverUid = prefs.getString(KEY_CTX_DRIVER_UID, "").orEmpty(),
        driverName = prefs.getString(KEY_CTX_DRIVER_NAME, "").orEmpty(),
        driverPhone = prefs.getString(KEY_CTX_DRIVER_PHONE, "").orEmpty(),
        emergencyContactPhone = prefs.getString(KEY_CTX_EMERGENCY_PHONE, "").orEmpty(),
        bloodGroup = prefs.getString(KEY_CTX_BLOOD_GROUP, "").orEmpty(),
        vehicleId = prefs.getString(KEY_CTX_VEHICLE_ID, "").orEmpty(),
        vehicleModel = prefs.getString(KEY_CTX_VEHICLE_MODEL, "").orEmpty(),
        vehiclePlate = prefs.getString(KEY_CTX_VEHICLE_PLATE, "").orEmpty(),
        vehicleType = prefs.getString(KEY_CTX_VEHICLE_TYPE, "").orEmpty(),
        vehicleColor = prefs.getString(KEY_CTX_VEHICLE_COLOR, "").orEmpty(),
        journeyStartedAtMs = prefs.getLong(KEY_TRIP_STARTED_AT_MS, 0L),
        startLat = Double.fromBits(prefs.getLong(KEY_TRIP_START_LAT_BITS, 0.0.toRawBits())),
        startLng = Double.fromBits(prefs.getLong(KEY_TRIP_START_LNG_BITS, 0.0.toRawBits())),
        lastLat = Double.fromBits(prefs.getLong(KEY_TRIP_LAST_LAT_BITS, 0.0.toRawBits())),
        lastLng = Double.fromBits(prefs.getLong(KEY_TRIP_LAST_LNG_BITS, 0.0.toRawBits())),
        totalDistanceKm = Double.fromBits(prefs.getLong(KEY_TRIP_DISTANCE_KM_BITS, 0.0.toRawBits())),
        maxSpeedKmh = Double.fromBits(prefs.getLong(KEY_TRIP_MAX_SPEED_BITS, 0.0.toRawBits())),
        speedSumKmh = Double.fromBits(prefs.getLong(KEY_TRIP_SPEED_SUM_BITS, 0.0.toRawBits())),
        speedSampleCount = prefs.getInt(KEY_TRIP_SPEED_COUNT, 0),
    )

    fun saveJourneyContext(context: PersistedJourneyContext) {
        prefs.edit()
            .putString(KEY_CTX_JOURNEY_ID, context.activeJourneyId)
            .putString(KEY_CTX_DRIVER_UID, context.activeDriverUid)
            .putString(KEY_CTX_DRIVER_NAME, context.driverName)
            .putString(KEY_CTX_DRIVER_PHONE, context.driverPhone)
            .putString(KEY_CTX_EMERGENCY_PHONE, context.emergencyContactPhone)
            .putString(KEY_CTX_BLOOD_GROUP, context.bloodGroup)
            .putString(KEY_CTX_VEHICLE_ID, context.vehicleId)
            .putString(KEY_CTX_VEHICLE_MODEL, context.vehicleModel)
            .putString(KEY_CTX_VEHICLE_PLATE, context.vehiclePlate)
            .putString(KEY_CTX_VEHICLE_TYPE, context.vehicleType)
            .putString(KEY_CTX_VEHICLE_COLOR, context.vehicleColor)
            .putLong(KEY_TRIP_STARTED_AT_MS, context.journeyStartedAtMs)
            .putLong(KEY_TRIP_START_LAT_BITS, context.startLat.toRawBits())
            .putLong(KEY_TRIP_START_LNG_BITS, context.startLng.toRawBits())
            .putLong(KEY_TRIP_LAST_LAT_BITS, context.lastLat.toRawBits())
            .putLong(KEY_TRIP_LAST_LNG_BITS, context.lastLng.toRawBits())
            .putLong(KEY_TRIP_DISTANCE_KM_BITS, context.totalDistanceKm.toRawBits())
            .putLong(KEY_TRIP_MAX_SPEED_BITS, context.maxSpeedKmh.toRawBits())
            .putLong(KEY_TRIP_SPEED_SUM_BITS, context.speedSumKmh.toRawBits())
            .putInt(KEY_TRIP_SPEED_COUNT, context.speedSampleCount)
            .apply()
    }

    fun clearTripAccumulators() {
        prefs.edit()
            .remove(KEY_CTX_JOURNEY_ID)
            .remove(KEY_TRIP_STARTED_AT_MS)
            .remove(KEY_TRIP_START_LAT_BITS)
            .remove(KEY_TRIP_START_LNG_BITS)
            .remove(KEY_TRIP_LAST_LAT_BITS)
            .remove(KEY_TRIP_LAST_LNG_BITS)
            .remove(KEY_TRIP_DISTANCE_KM_BITS)
            .remove(KEY_TRIP_MAX_SPEED_BITS)
            .remove(KEY_TRIP_SPEED_SUM_BITS)
            .remove(KEY_TRIP_SPEED_COUNT)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "evati_safety_timer"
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

        private const val KEY_CTX_JOURNEY_ID = "ctx_journey_id"
        private const val KEY_CTX_DRIVER_UID = "ctx_driver_uid"
        private const val KEY_CTX_DRIVER_NAME = "ctx_driver_name"
        private const val KEY_CTX_DRIVER_PHONE = "ctx_driver_phone"
        private const val KEY_CTX_EMERGENCY_PHONE = "ctx_emergency_phone"
        private const val KEY_CTX_BLOOD_GROUP = "ctx_blood_group"
        private const val KEY_CTX_VEHICLE_ID = "ctx_vehicle_id"
        private const val KEY_CTX_VEHICLE_MODEL = "ctx_vehicle_model"
        private const val KEY_CTX_VEHICLE_PLATE = "ctx_vehicle_plate"
        private const val KEY_CTX_VEHICLE_TYPE = "ctx_vehicle_type"
        private const val KEY_CTX_VEHICLE_COLOR = "ctx_vehicle_color"
        private const val KEY_TRIP_STARTED_AT_MS = "trip_started_at_ms"
        private const val KEY_TRIP_START_LAT_BITS = "trip_start_lat_bits"
        private const val KEY_TRIP_START_LNG_BITS = "trip_start_lng_bits"
        private const val KEY_TRIP_LAST_LAT_BITS = "trip_last_lat_bits"
        private const val KEY_TRIP_LAST_LNG_BITS = "trip_last_lng_bits"
        private const val KEY_TRIP_DISTANCE_KM_BITS = "trip_distance_km_bits"
        private const val KEY_TRIP_MAX_SPEED_BITS = "trip_max_speed_bits"
        private const val KEY_TRIP_SPEED_SUM_BITS = "trip_speed_sum_bits"
        private const val KEY_TRIP_SPEED_COUNT = "trip_speed_count"
    }
}
