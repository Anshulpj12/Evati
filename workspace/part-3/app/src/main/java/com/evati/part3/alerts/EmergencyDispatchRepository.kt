package com.evati.part3.alerts

import android.content.Context
import android.content.SharedPreferences
import com.evati.part3.contract.EmergencyDispatchGateway
import com.evati.part3.contract.EmergencyDispatchOutcome
import com.evati.part3.contract.EmergencyDispatchRequest
import com.evati.part3.contract.ProviderDirectoryGateway
import com.evati.part3.contract.UserLocationSyncGateway
import com.evati.part3.model.AccidentHotspot
import com.evati.part3.model.AlertStatus
import com.evati.part3.model.DispatchLogEntry
import com.evati.part3.model.EmergencyAlert
import com.evati.part3.model.EmergencyProvider
import com.evati.part3.model.HotspotRiskLevel
import com.evati.part3.model.ProviderType
import com.evati.part3.model.TriggerSource
import com.evati.part3.model.VerificationStatus
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Candidate active journey user evaluated for 10 km proximity safety alerts.
 */
data class NearbyUserCandidate(
    val uid: String,
    val latitude: Double,
    val longitude: Double,
    val isJourneyActive: Boolean = true,
    val acceptsProximityAlerts: Boolean = true,
    val fcmToken: String = ""
)

/**
 * Nearest verified hospital match paired with its Haversine distance in kilometers.
 */
data class NearestProviderMatch(
    val provider: EmergencyProvider,
    val distanceKm: Double
)

/**
 * Nearby user match paired with its Haversine distance in kilometers.
 */
data class NearbyUserMatch(
    val user: NearbyUserCandidate,
    val distanceKm: Double
)

/**
 * Privacy-preserving obfuscated coordinate pair used for nearby driver broadcasts.
 */
data class ObfuscatedLocation(
    val latitude: Double,
    val longitude: Double
)

/**
 * Pure, deterministic dispatch routing, proximity matching, coordinate obfuscation,
 * and accident hotspot scoring functions shared by client fallback and unit tests.
 */
object EmergencyDispatchCalculator {

    /**
     * Finds the nearest verified [ProviderType.HOSPITAL] within [maxRadiusKm] of the crash site.
     */
    fun findNearestVerifiedHospital(
        crashLatitude: Double,
        crashLongitude: Double,
        providers: List<EmergencyProvider>,
        maxRadiusKm: Double = 100.0
    ): NearestProviderMatch? {
        if (maxRadiusKm < 0.0) return null
        return providers.asSequence()
            .filter {
                it.verificationStatusEnum() == VerificationStatus.VERIFIED &&
                    it.providerTypeEnum() == ProviderType.HOSPITAL
            }
            .map { provider ->
                val distanceKm = GeoHashHelper.haversineDistanceKm(
                    crashLatitude,
                    crashLongitude,
                    provider.latitude,
                    provider.longitude
                )
                NearestProviderMatch(provider = provider, distanceKm = distanceKm)
            }
            .filter { it.distanceKm <= maxRadiusKm }
            .minByOrNull { it.distanceKm }
    }

    /**
     * Finds active journey users who opted into proximity alerts within [radiusKm] of the crash,
     * excluding the crashing driver ([driverUid]) and sorting ascending by distance.
     */
    fun findNearbyUsers(
        crashLatitude: Double,
        crashLongitude: Double,
        driverUid: String,
        users: List<NearbyUserCandidate>,
        radiusKm: Double = 10.0
    ): List<NearbyUserMatch> {
        if (radiusKm < 0.0) return emptyList()
        return users.asSequence()
            .filter { it.uid.isNotBlank() && it.uid != driverUid }
            .filter { it.isJourneyActive && it.acceptsProximityAlerts }
            .map { candidate ->
                val distanceKm = GeoHashHelper.haversineDistanceKm(
                    crashLatitude,
                    crashLongitude,
                    candidate.latitude,
                    candidate.longitude
                )
                NearbyUserMatch(user = candidate, distanceKm = distanceKm)
            }
            .filter { it.distanceKm <= radiusKm }
            .sortedBy { it.distanceKm }
            .toList()
    }

    /**
     * Rounds exact GPS coordinates to [decimalPlaces] (default 3 = ~111 m precision) so nearby
     * driver alerts avoid exposing exact victim coordinates.
     */
    fun obfuscateCoordinates(
        latitude: Double,
        longitude: Double,
        decimalPlaces: Int = 3
    ): ObfuscatedLocation {
        val safePlaces = decimalPlaces.coerceIn(0, 6)
        val scale = 10.0.pow(safePlaces)
        val approxLat = ((latitude.coerceIn(-90.0, 90.0) * scale).roundToLong() / scale)
            .coerceIn(-90.0, 90.0)
        val approxLon = ((longitude.coerceIn(-180.0, 180.0) * scale).roundToLong() / scale)
            .coerceIn(-180.0, 180.0)
        return ObfuscatedLocation(latitude = approxLat, longitude = approxLon)
    }

    /**
     * Maps cumulative incident counts in a hotspot cell to a [HotspotRiskLevel].
     */
    fun calculateRiskLevel(incidentCount: Int): HotspotRiskLevel = when {
        incidentCount >= 10 -> HotspotRiskLevel.CRITICAL
        incidentCount >= 6 -> HotspotRiskLevel.HIGH
        incidentCount >= 3 -> HotspotRiskLevel.MODERATE
        else -> HotspotRiskLevel.LOW
    }

    /**
     * Computes a canonical normalized hotspot risk score in `[0.0, 1.0]` matching Cloud Functions
     * `computeHotspotRisk` and Part 4 `HeatmapLayer`.
     */
    fun calculateRiskScore(incidentCount: Int): Double =
        (incidentCount / 10.0).coerceIn(0.0, 1.0)
}

/**
 * Combined Part 3 repository interface unifying emergency dispatch, provider radius lookup,
 * live user location sync, and reactive dashboard state streams.
 */
interface EmergencyDispatchRepository :
    EmergencyDispatchGateway,
    ProviderDirectoryGateway,
    UserLocationSyncGateway {

    val isFirebaseConfigured: Boolean
    val activeAlertsState: StateFlow<List<EmergencyAlert>>
    val recentDispatchLogsState: StateFlow<List<DispatchLogEntry>>
    val hotspotsState: StateFlow<List<AccidentHotspot>>

    /**
     * Transitions an emergency alert's status and records an audit log entry.
     */
    suspend fun updateAlertStatus(
        alertId: String,
        status: AlertStatus,
        actorUid: String = ""
    ): Result<Unit>

    /**
     * Returns seeded demo providers for offline preview and pre-Firebase testing.
     */
    fun getSeededDemoProviders(): List<EmergencyProvider>

    /**
     * Inserts or updates a provider in the in-memory demo directory so offline dispatch stays
     * in sync with registrations and simulated verifications.
     */
    fun upsertDemoProvider(provider: EmergencyProvider)

    /**
     * Returns the locally cached FCM device registration token, if available.
     */
    fun getCachedFcmToken(): String
}

/**
 * Production and offline-fallback implementation of [EmergencyDispatchRepository].
 * Automatically uses Cloud Functions + Firestore when Firebase is configured, and falls back
 * to an interactive seeded in-memory store when `google-services.json` is absent.
 */
class FirebaseEmergencyDispatchRepository(context: Context) : EmergencyDispatchRepository {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val isFirebaseConfigured: Boolean = FirebaseApp.getApps(appContext).isNotEmpty()

    private val firestore: FirebaseFirestore? by lazy {
        if (isFirebaseConfigured) FirebaseFirestore.getInstance() else null
    }

    private val functions: FirebaseFunctions? by lazy {
        if (isFirebaseConfigured) FirebaseFunctions.getInstance() else null
    }

    private val _demoProvidersState = MutableStateFlow(buildSeededProviders())
    private val demoUsers = LinkedHashMap<String, NearbyUserCandidate>().apply {
        buildSeededNearbyUsers().forEach { put(it.uid, it) }
    }

    private val _activeAlertsState = MutableStateFlow(
        if (isFirebaseConfigured) emptyList() else buildSeededActiveAlerts()
    )
    override val activeAlertsState: StateFlow<List<EmergencyAlert>> =
        _activeAlertsState.asStateFlow()

    private val _recentDispatchLogsState = MutableStateFlow(
        if (isFirebaseConfigured) emptyList() else buildSeededDispatchLogs()
    )
    override val recentDispatchLogsState: StateFlow<List<DispatchLogEntry>> =
        _recentDispatchLogsState.asStateFlow()

    private val _hotspotsState = MutableStateFlow(
        if (isFirebaseConfigured) emptyList() else buildSeededHotspots()
    )
    override val hotspotsState: StateFlow<List<AccidentHotspot>> =
        _hotspotsState.asStateFlow()

    init {
        if (isFirebaseConfigured) {
            startFirestoreStateListeners()
        }
    }

    override suspend fun dispatchEmergencyAlert(
        request: EmergencyDispatchRequest
    ): Result<EmergencyDispatchOutcome> {
        if (isFirebaseConfigured) {
            val cloudResult = runCatching { dispatchViaCloudFunction(request) }
            if (cloudResult.isSuccess) {
                return cloudResult
            }
            return runCatching { dispatchViaFirestoreFallback(request) }
        }
        return runCatching { dispatchInOfflineDemo(request) }
    }

    override fun observeActiveAlertsNear(
        latitude: Double,
        longitude: Double,
        radiusKm: Double
    ): Flow<List<EmergencyAlert>> {
        val db = firestore ?: return activeAlertsState.map { alerts ->
            alerts.filter { alert ->
                alert.isActive() &&
                    GeoHashHelper.haversineDistanceKm(
                        latitude,
                        longitude,
                        alert.latitude,
                        alert.longitude
                    ) <= radiusKm
            }.sortedByDescending { it.createdAtEpochMs }
        }

        return callbackFlow {
            val registration = db.collection(COLLECTION_ALERTS)
                .orderBy("createdAtEpochMs", Query.Direction.DESCENDING)
                .limit(100)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val alerts = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        doc.data?.let { data ->
                            val parsed = EmergencyAlert.fromMap(data)
                            if (parsed.alertId.isBlank()) parsed.copy(alertId = doc.id) else parsed
                        }
                    }.filter { alert ->
                        alert.isActive() &&
                            GeoHashHelper.haversineDistanceKm(
                                latitude,
                                longitude,
                                alert.latitude,
                                alert.longitude
                            ) <= radiusKm
                    }
                    trySend(alerts)
                }
            awaitClose { registration.remove() }
        }
    }

    override fun observeHotspotsNear(
        latitude: Double,
        longitude: Double,
        radiusKm: Double
    ): Flow<List<AccidentHotspot>> {
        val db = firestore ?: return hotspotsState.map { hotspots ->
            hotspots.filter { hotspot ->
                GeoHashHelper.haversineDistanceKm(
                    latitude,
                    longitude,
                    hotspot.centerLatitude,
                    hotspot.centerLongitude
                ) <= radiusKm
            }.sortedByDescending { it.riskScore }
        }

        return callbackFlow {
            val registration = db.collection(COLLECTION_HOTSPOTS)
                .orderBy("riskScore", Query.Direction.DESCENDING)
                .limit(150)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val hotspots = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        doc.data?.let { data ->
                            val parsed = AccidentHotspot.fromMap(data)
                            if (parsed.hotspotId.isBlank()) parsed.copy(hotspotId = doc.id) else parsed
                        }
                    }.filter { hotspot ->
                        GeoHashHelper.haversineDistanceKm(
                            latitude,
                            longitude,
                            hotspot.centerLatitude,
                            hotspot.centerLongitude
                        ) <= radiusKm
                    }
                    trySend(hotspots)
                }
            awaitClose { registration.remove() }
        }
    }

    override fun observeVerifiedProvidersNear(
        latitude: Double,
        longitude: Double,
        radiusKm: Double
    ): Flow<List<EmergencyProvider>> {
        val db = firestore ?: return _demoProvidersState.map { providers ->
            providers.filter { provider ->
                provider.verificationStatusEnum() == VerificationStatus.VERIFIED &&
                    GeoHashHelper.haversineDistanceKm(
                        latitude,
                        longitude,
                        provider.latitude,
                        provider.longitude
                    ) <= radiusKm
            }.sortedBy {
                GeoHashHelper.haversineDistanceKm(latitude, longitude, it.latitude, it.longitude)
            }
        }

        return callbackFlow {
            val registration = db.collection(COLLECTION_PROVIDERS)
                .whereEqualTo("verificationStatus", VerificationStatus.VERIFIED.name)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val providers = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        doc.data?.let { data ->
                            val parsed = EmergencyProvider.fromMap(data)
                            if (parsed.providerId.isBlank()) parsed.copy(providerId = doc.id) else parsed
                        }
                    }.filter { provider ->
                        GeoHashHelper.haversineDistanceKm(
                            latitude,
                            longitude,
                            provider.latitude,
                            provider.longitude
                        ) <= radiusKm
                    }.sortedBy {
                        GeoHashHelper.haversineDistanceKm(latitude, longitude, it.latitude, it.longitude)
                    }
                    trySend(providers)
                }
            awaitClose { registration.remove() }
        }
    }

    override suspend fun getVerifiedProvidersInRadius(
        latitude: Double,
        longitude: Double,
        radiusKm: Double
    ): Result<List<EmergencyProvider>> = runCatching {
        val db = firestore
        if (db == null) {
            return@runCatching _demoProvidersState.value
                .filter { it.verificationStatusEnum() == VerificationStatus.VERIFIED }
                .filter {
                    GeoHashHelper.haversineDistanceKm(
                        latitude,
                        longitude,
                        it.latitude,
                        it.longitude
                    ) <= radiusKm
                }
                .sortedBy {
                    GeoHashHelper.haversineDistanceKm(latitude, longitude, it.latitude, it.longitude)
                }
        }

        val bounds = GeoHashHelper.queryBoundsForRadius(latitude, longitude, radiusKm)
        val snapshots = coroutineScope {
            bounds.map { (startHash, endHash) ->
                async(Dispatchers.IO) {
                    db.collection(COLLECTION_PROVIDERS)
                        .whereEqualTo("verificationStatus", VerificationStatus.VERIFIED.name)
                        .orderBy("geohash")
                        .startAt(startHash)
                        .endAt(endHash)
                        .get()
                        .await()
                }
            }.awaitAll()
        }

        val deduped = LinkedHashMap<String, EmergencyProvider>()
        for (snap in snapshots) {
            for (doc in snap.documents) {
                val data = doc.data ?: continue
                val parsed = EmergencyProvider.fromMap(data)
                val withId = if (parsed.providerId.isBlank()) parsed.copy(providerId = doc.id) else parsed
                deduped[withId.providerId] = withId
            }
        }

        deduped.values
            .filter {
                GeoHashHelper.haversineDistanceKm(
                    latitude,
                    longitude,
                    it.latitude,
                    it.longitude
                ) <= radiusKm
            }
            .sortedBy {
                GeoHashHelper.haversineDistanceKm(latitude, longitude, it.latitude, it.longitude)
            }
    }

    override suspend fun updateLiveUserLocation(
        uid: String,
        latitude: Double,
        longitude: Double,
        isJourneyActive: Boolean,
        acceptsProximityAlerts: Boolean,
        fcmToken: String
    ): Result<Unit> = runCatching {
        require(uid.isNotBlank()) { "User uid cannot be blank" }
        val resolvedToken = fcmToken.ifBlank { getCachedFcmToken() }
        if (fcmToken.isNotBlank()) {
            cacheFcmToken(appContext, fcmToken)
        }

        val db = firestore
        if (db == null) {
            synchronized(demoUsers) {
                demoUsers[uid] = NearbyUserCandidate(
                    uid = uid,
                    latitude = latitude,
                    longitude = longitude,
                    isJourneyActive = isJourneyActive,
                    acceptsProximityAlerts = acceptsProximityAlerts,
                    fcmToken = resolvedToken
                )
            }
            return@runCatching
        }

        val geohash = GeoHashHelper.encode(latitude, longitude, precision = 9)
        val payload = hashMapOf<String, Any?>(
            "uid" to uid,
            "latitude" to latitude,
            "longitude" to longitude,
            "geohash" to geohash,
            "isJourneyActive" to isJourneyActive,
            "acceptsProximityAlerts" to acceptsProximityAlerts,
            "updatedAtEpochMs" to System.currentTimeMillis()
        )
        if (resolvedToken.isNotBlank()) {
            payload["fcmToken"] = resolvedToken
        }

        db.collection(COLLECTION_USER_LOCATIONS)
            .document(uid)
            .set(payload, SetOptions.merge())
            .await()
    }

    override suspend fun updateAlertStatus(
        alertId: String,
        status: AlertStatus,
        actorUid: String
    ): Result<Unit> = runCatching {
        require(alertId.isNotBlank()) { "alertId cannot be blank" }
        val now = System.currentTimeMillis()

        val db = firestore
        if (db == null) {
            var updatedAlert: EmergencyAlert? = null
            _activeAlertsState.update { current ->
                current.map { alert ->
                    if (alert.alertId == alertId) {
                        val next = alert.copy(status = status.name, updatedAtEpochMs = now)
                        updatedAlert = next
                        next
                    } else {
                        alert
                    }
                }.filter { it.isActive() }
            }
            val logEntry = DispatchLogEntry(
                logId = "log-${UUID.randomUUID().toString().take(8)}",
                alertId = alertId,
                eventType = "STATUS_${status.name}",
                targetProviderId = updatedAlert?.assignedHospitalId.orEmpty(),
                targetProviderName = updatedAlert?.assignedHospitalName.orEmpty(),
                distanceKm = updatedAlert?.assignedHospitalDistanceKm ?: 0.0,
                notifiedUserCount = updatedAlert?.notifiedUserCount ?: 0,
                actorUid = actorUid.ifBlank { "responder-demo" },
                details = "Alert transitioned to ${status.displayName}",
                createdAtEpochMs = now
            )
            _recentDispatchLogsState.update { logs -> (listOf(logEntry) + logs).take(50) }
            return@runCatching
        }

        val fnCall = runCatching {
            functions?.getHttpsCallable(CALLABLE_UPDATE_ALERT_STATUS)
                ?.call(mapOf("alertId" to alertId, "status" to status.name))
                ?.await()
        }
        if (fnCall.isSuccess) return@runCatching

        db.collection(COLLECTION_ALERTS)
            .document(alertId)
            .update(
                mapOf(
                    "status" to status.name,
                    "updatedAtEpochMs" to now
                )
            )
            .await()

        val logId = "log_${now}_${UUID.randomUUID().toString().take(6)}"
        val logEntry = DispatchLogEntry(
            logId = logId,
            alertId = alertId,
            eventType = "STATUS_UPDATED",
            actorUid = actorUid,
            details = "Alert transitioned to ${status.displayName}",
            createdAtEpochMs = now
        )
        runCatching {
            db.collection(COLLECTION_ALERTS)
                .document(alertId)
                .collection(COLLECTION_DISPATCH_LOGS)
                .document(logId)
                .set(logEntry.toFirestoreMap())
                .await()
        }
    }

    override fun getSeededDemoProviders(): List<EmergencyProvider> = _demoProvidersState.value

    override fun upsertDemoProvider(provider: EmergencyProvider) {
        if (provider.providerId.isBlank()) return
        _demoProvidersState.update { current ->
            val index = current.indexOfFirst { it.providerId == provider.providerId }
            if (index >= 0) {
                current.toMutableList().apply { set(index, provider) }
            } else {
                listOf(provider) + current
            }
        }
    }

    override fun getCachedFcmToken(): String = prefs.getString(KEY_FCM_TOKEN, "").orEmpty()

    private suspend fun dispatchViaCloudFunction(
        request: EmergencyDispatchRequest
    ): EmergencyDispatchOutcome {
        val db = firestore ?: error("Firestore unavailable")
        val fn = functions ?: error("FirebaseFunctions unavailable")
        val generatedAlertId = "alert_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val geohash = GeoHashHelper.encode(request.latitude, request.longitude, precision = 9)
        val approx = EmergencyDispatchCalculator.obfuscateCoordinates(request.latitude, request.longitude)
        val payload = hashMapOf<String, Any?>(
            "alertId" to generatedAlertId,
            "driverUid" to request.driverUid,
            "driverName" to request.driverName,
            "driverPhone" to request.driverPhone,
            "emergencyContactPhone" to request.emergencyContactPhone,
            "bloodGroup" to request.bloodGroup,
            "vehicleId" to request.vehicleId,
            "vehicleModel" to request.vehicleModel,
            "vehiclePlate" to request.vehiclePlate,
            "vehicleType" to request.vehicleType,
            "vehicleColor" to request.vehicleColor,
            "triggerSource" to request.triggerSource.name,
            "speedBeforeDropKmh" to request.speedBeforeDropKmh,
            "speedAfterDropKmh" to request.speedAfterDropKmh,
            "latitude" to request.latitude,
            "longitude" to request.longitude,
            "geohash" to geohash,
            "approxLatitude" to approx.latitude,
            "approxLongitude" to approx.longitude
        )

        val result = fn.getHttpsCallable(CALLABLE_DISPATCH_ALERT)
            .call(payload)
            .await()

        @Suppress("UNCHECKED_CAST")
        val resultMap = result.data as? Map<String, Any?> ?: emptyMap()
        val alertId = resultMap["alertId"]?.toString()?.takeIf { it.isNotBlank() } ?: generatedAlertId

        @Suppress("UNCHECKED_CAST")
        val alertMap = resultMap["alert"] as? Map<String, Any?>
        val alert = if (alertMap != null) {
            EmergencyAlert.fromMap(alertMap).let {
                if (it.alertId.isBlank()) it.copy(alertId = alertId) else it
            }
        } else {
            val refreshedDoc = db.collection(COLLECTION_ALERTS).document(alertId).get().await()
            refreshedDoc.data?.let { data ->
                EmergencyAlert.fromMap(data).let {
                    if (it.alertId.isBlank()) it.copy(alertId = alertId) else it
                }
            } ?: buildFallbackAlertFromRequest(request, alertId, geohash, resultMap)
        }

        val nearestHospital = if (alert.assignedHospitalId.isNotBlank()) {
            db.collection(COLLECTION_PROVIDERS)
                .document(alert.assignedHospitalId)
                .get()
                .await()
                .data
                ?.let { data ->
                    val parsed = EmergencyProvider.fromMap(data)
                    if (parsed.providerId.isBlank()) parsed.copy(providerId = alert.assignedHospitalId) else parsed
                }
        } else {
            null
        }

        val distanceKm = (resultMap["assignedHospitalDistanceKm"] as? Number)?.toDouble()
            ?: (resultMap["nearestHospitalDistanceKm"] as? Number)?.toDouble()
            ?: if (alert.assignedHospitalId.isNotBlank()) alert.assignedHospitalDistanceKm else null
        val nearbyCount = (resultMap["notifiedUserCount"] as? Number)?.toInt()
            ?: (resultMap["nearbyNotifiedUserCount"] as? Number)?.toInt()
            ?: alert.notifiedUserCount

        return EmergencyDispatchOutcome(
            alert = alert,
            nearestHospital = nearestHospital,
            nearestHospitalDistanceKm = distanceKm,
            nearbyNotifiedUserCount = nearbyCount,
            dispatchedViaCloud = true
        )
    }

    private suspend fun dispatchViaFirestoreFallback(
        request: EmergencyDispatchRequest
    ): EmergencyDispatchOutcome {
        val db = firestore ?: error("Firestore unavailable")
        val now = System.currentTimeMillis()
        val alertId = "alert_${now}_${UUID.randomUUID().toString().take(6)}"
        val geohash9 = GeoHashHelper.encode(request.latitude, request.longitude, precision = 9)
        val approx = EmergencyDispatchCalculator.obfuscateCoordinates(request.latitude, request.longitude)

        val nearbyProviders = getVerifiedProvidersInRadius(
            request.latitude,
            request.longitude,
            radiusKm = 100.0
        ).getOrDefault(emptyList())
        val nearestHospitalMatch = EmergencyDispatchCalculator.findNearestVerifiedHospital(
            crashLatitude = request.latitude,
            crashLongitude = request.longitude,
            providers = nearbyProviders,
            maxRadiusKm = 100.0
        )

        val nearbyUserCount = countNearbyActiveUsersFirestore(
            db = db,
            crashLatitude = request.latitude,
            crashLongitude = request.longitude,
            driverUid = request.driverUid
        )

        // Create document with status == CREATED first to satisfy Firestore create security rules.
        val createdAlert = EmergencyAlert(
            alertId = alertId,
            driverUid = request.driverUid,
            driverName = request.driverName,
            driverPhone = request.driverPhone,
            emergencyContactPhone = request.emergencyContactPhone,
            bloodGroup = request.bloodGroup,
            vehicleId = request.vehicleId,
            vehicleModel = request.vehicleModel,
            vehiclePlate = request.vehiclePlate,
            vehicleType = request.vehicleType,
            vehicleColor = request.vehicleColor,
            triggerSource = request.triggerSource.name,
            speedBeforeDropKmh = request.speedBeforeDropKmh,
            speedAfterDropKmh = request.speedAfterDropKmh,
            latitude = request.latitude,
            longitude = request.longitude,
            geohash = geohash9,
            approxLatitude = approx.latitude,
            approxLongitude = approx.longitude,
            status = AlertStatus.CREATED.name,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )

        val alertRef = db.collection(COLLECTION_ALERTS).document(alertId)
        alertRef.set(createdAlert.toFirestoreMap()).await()

        val finalStatus = if (nearestHospitalMatch != null) {
            AlertStatus.DISPATCHED.name
        } else {
            AlertStatus.CREATED.name
        }
        val assignedId = nearestHospitalMatch?.provider?.providerId.orEmpty()
        val assignedName = nearestHospitalMatch?.provider?.name.orEmpty()
        val assignedDistanceKm = nearestHospitalMatch?.distanceKm ?: 0.0

        val alert = createdAlert.copy(
            status = finalStatus,
            assignedHospitalId = assignedId,
            assignedHospitalName = assignedName,
            assignedHospitalDistanceKm = assignedDistanceKm,
            notifiedUserCount = nearbyUserCount
        )

        if (nearestHospitalMatch != null || nearbyUserCount > 0) {
            alertRef.update(
                mapOf(
                    "status" to finalStatus,
                    "assignedHospitalId" to assignedId,
                    "assignedHospitalName" to assignedName,
                    "assignedHospitalDistanceKm" to assignedDistanceKm,
                    "notifiedUserCount" to nearbyUserCount,
                    "updatedAtEpochMs" to System.currentTimeMillis()
                )
            ).await()
        }

        val logId = "log_${now}_${UUID.randomUUID().toString().take(6)}"
        val logEntry = DispatchLogEntry(
            logId = logId,
            alertId = alertId,
            eventType = if (nearestHospitalMatch != null) "HOSPITAL_DISPATCHED" else "ALERT_CREATED",
            targetProviderId = alert.assignedHospitalId,
            targetProviderName = alert.assignedHospitalName,
            distanceKm = alert.assignedHospitalDistanceKm,
            notifiedUserCount = nearbyUserCount,
            actorUid = request.driverUid,
            details = if (nearestHospitalMatch != null) {
                "Dispatched to ${nearestHospitalMatch.provider.name} (${String.format("%.2f", nearestHospitalMatch.distanceKm)} km) and alerted $nearbyUserCount nearby driver(s)."
            } else {
                "Alert created; no verified hospital found within 100 km."
            },
            createdAtEpochMs = now
        )
        runCatching {
            alertRef.collection(COLLECTION_DISPATCH_LOGS)
                .document(logId)
                .set(logEntry.toFirestoreMap())
                .await()
        }

        recordHotspotInFirestore(db, request.latitude, request.longitude, now)

        return EmergencyDispatchOutcome(
            alert = alert,
            nearestHospital = nearestHospitalMatch?.provider,
            nearestHospitalDistanceKm = nearestHospitalMatch?.distanceKm,
            nearbyNotifiedUserCount = nearbyUserCount,
            dispatchedViaCloud = false
        )
    }

    private fun dispatchInOfflineDemo(request: EmergencyDispatchRequest): EmergencyDispatchOutcome {
        val now = System.currentTimeMillis()
        val alertId = "demo-alert-${UUID.randomUUID().toString().take(8)}"
        val geohash9 = GeoHashHelper.encode(request.latitude, request.longitude, precision = 9)
        val approx = EmergencyDispatchCalculator.obfuscateCoordinates(request.latitude, request.longitude)

        val nearestMatch = EmergencyDispatchCalculator.findNearestVerifiedHospital(
            crashLatitude = request.latitude,
            crashLongitude = request.longitude,
            providers = _demoProvidersState.value,
            maxRadiusKm = 100.0
        )

        val userCandidates = synchronized(demoUsers) { demoUsers.values.toList() }
        val nearbyMatches = EmergencyDispatchCalculator.findNearbyUsers(
            crashLatitude = request.latitude,
            crashLongitude = request.longitude,
            driverUid = request.driverUid,
            users = userCandidates,
            radiusKm = PROXIMITY_RADIUS_KM
        )

        val alert = EmergencyAlert(
            alertId = alertId,
            driverUid = request.driverUid,
            driverName = request.driverName,
            driverPhone = request.driverPhone,
            emergencyContactPhone = request.emergencyContactPhone,
            bloodGroup = request.bloodGroup,
            vehicleId = request.vehicleId,
            vehicleModel = request.vehicleModel,
            vehiclePlate = request.vehiclePlate,
            vehicleType = request.vehicleType,
            vehicleColor = request.vehicleColor,
            triggerSource = request.triggerSource.name,
            speedBeforeDropKmh = request.speedBeforeDropKmh,
            speedAfterDropKmh = request.speedAfterDropKmh,
            latitude = request.latitude,
            longitude = request.longitude,
            geohash = geohash9,
            approxLatitude = approx.latitude,
            approxLongitude = approx.longitude,
            status = if (nearestMatch != null) {
                AlertStatus.DISPATCHED.name
            } else {
                AlertStatus.CREATED.name
            },
            assignedHospitalId = nearestMatch?.provider?.providerId.orEmpty(),
            assignedHospitalName = nearestMatch?.provider?.name.orEmpty(),
            assignedHospitalDistanceKm = nearestMatch?.distanceKm ?: 0.0,
            notifiedUserCount = nearbyMatches.size,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )

        _activeAlertsState.update { current -> listOf(alert) + current }

        val logEntry = DispatchLogEntry(
            logId = "log-${UUID.randomUUID().toString().take(8)}",
            alertId = alertId,
            eventType = if (nearestMatch != null) "DEMO_DISPATCHED" else "DEMO_CREATED",
            targetProviderId = alert.assignedHospitalId,
            targetProviderName = alert.assignedHospitalName,
            distanceKm = alert.assignedHospitalDistanceKm,
            notifiedUserCount = nearbyMatches.size,
            actorUid = request.driverUid,
            details = if (nearestMatch != null) {
                "Routed to ${nearestMatch.provider.name} (${String.format("%.2f", nearestMatch.distanceKm)} km), notified ${nearbyMatches.size} nearby driver(s)."
            } else {
                "No verified hospital found within 100 km."
            },
            createdAtEpochMs = now
        )
        _recentDispatchLogsState.update { logs -> (listOf(logEntry) + logs).take(50) }

        val hotspotHash = GeoHashHelper.encode(request.latitude, request.longitude, precision = 6)
        val hotspotBounds = GeoHashHelper.decodeBounds(hotspotHash)
        _hotspotsState.update { current ->
            val existing = current.firstOrNull { it.geohash == hotspotHash }
            val nextCount = (existing?.incidentCount ?: 0) + 1
            val nextLevel = EmergencyDispatchCalculator.calculateRiskLevel(nextCount)
            val nextScore = EmergencyDispatchCalculator.calculateRiskScore(nextCount)
            val updatedHotspot = AccidentHotspot(
                hotspotId = existing?.hotspotId ?: hotspotHash,
                geohash = hotspotHash,
                centerLatitude = hotspotBounds.centerLat,
                centerLongitude = hotspotBounds.centerLon,
                incidentCount = nextCount,
                riskLevel = nextLevel.name,
                riskScore = nextScore,
                lastIncidentAtEpochMs = now,
                updatedAtEpochMs = now
            )
            listOf(updatedHotspot) + current.filterNot { it.geohash == hotspotHash }
        }

        return EmergencyDispatchOutcome(
            alert = alert,
            nearestHospital = nearestMatch?.provider,
            nearestHospitalDistanceKm = nearestMatch?.distanceKm,
            nearbyNotifiedUserCount = nearbyMatches.size,
            dispatchedViaCloud = false
        )
    }

    private suspend fun countNearbyActiveUsersFirestore(
        db: FirebaseFirestore,
        crashLatitude: Double,
        crashLongitude: Double,
        driverUid: String
    ): Int = runCatching {
        val bounds = GeoHashHelper.queryBoundsForRadius(
            crashLatitude,
            crashLongitude,
            radiusKm = PROXIMITY_RADIUS_KM
        )
        val snapshots = coroutineScope {
            bounds.map { (startHash, endHash) ->
                async(Dispatchers.IO) {
                    db.collection(COLLECTION_USER_LOCATIONS)
                        .whereEqualTo("isJourneyActive", true)
                        .orderBy("geohash")
                        .startAt(startHash)
                        .endAt(endHash)
                        .get()
                        .await()
                }
            }.awaitAll()
        }

        val candidates = LinkedHashMap<String, NearbyUserCandidate>()
        for (snap in snapshots) {
            for (doc in snap.documents) {
                val data = doc.data ?: continue
                val uid = data["uid"]?.toString().orEmpty().ifBlank { doc.id }
                val lat = (data["latitude"] as? Number)?.toDouble() ?: continue
                val lon = (data["longitude"] as? Number)?.toDouble() ?: continue
                val active = data["isJourneyActive"] as? Boolean ?: false
                val accepts = data["acceptsProximityAlerts"] as? Boolean ?: true
                candidates[uid] = NearbyUserCandidate(
                    uid = uid,
                    latitude = lat,
                    longitude = lon,
                    isJourneyActive = active,
                    acceptsProximityAlerts = accepts,
                    fcmToken = data["fcmToken"]?.toString().orEmpty()
                )
            }
        }

        EmergencyDispatchCalculator.findNearbyUsers(
            crashLatitude = crashLatitude,
            crashLongitude = crashLongitude,
            driverUid = driverUid,
            users = candidates.values.toList(),
            radiusKm = PROXIMITY_RADIUS_KM
        ).size
    }.getOrDefault(0)

    private suspend fun recordHotspotInFirestore(
        db: FirebaseFirestore,
        latitude: Double,
        longitude: Double,
        nowEpochMs: Long
    ) {
        runCatching {
            val hotspotHash = GeoHashHelper.encode(latitude, longitude, precision = 6)
            val bounds = GeoHashHelper.decodeBounds(hotspotHash)
            val docRef = db.collection(COLLECTION_HOTSPOTS).document(hotspotHash)
            val existing = docRef.get().await().data?.let { AccidentHotspot.fromMap(it) }
            val nextCount = (existing?.incidentCount ?: 0) + 1
            val nextLevel = EmergencyDispatchCalculator.calculateRiskLevel(nextCount)
            val nextScore = EmergencyDispatchCalculator.calculateRiskScore(nextCount)
            val updated = AccidentHotspot(
                hotspotId = hotspotHash,
                geohash = hotspotHash,
                centerLatitude = bounds.centerLat,
                centerLongitude = bounds.centerLon,
                incidentCount = nextCount,
                riskLevel = nextLevel.name,
                riskScore = nextScore,
                lastIncidentAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs
            )
            docRef.set(updated.toFirestoreMap(), SetOptions.merge()).await()
        }
    }

    private fun startFirestoreStateListeners() {
        val db = firestore ?: return

        db.collection(COLLECTION_ALERTS)
            .orderBy("createdAtEpochMs", Query.Direction.DESCENDING)
            .limit(50)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val alerts = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { data ->
                        val parsed = EmergencyAlert.fromMap(data)
                        if (parsed.alertId.isBlank()) parsed.copy(alertId = doc.id) else parsed
                    }
                }.filter { it.isActive() }
                _activeAlertsState.value = alerts
            }

        db.collectionGroup(COLLECTION_DISPATCH_LOGS)
            .orderBy("createdAtEpochMs", Query.Direction.DESCENDING)
            .limit(50)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val logs = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { data ->
                        val parsed = DispatchLogEntry.fromMap(data)
                        if (parsed.logId.isBlank()) parsed.copy(logId = doc.id) else parsed
                    }
                }
                _recentDispatchLogsState.value = logs
            }

        db.collection(COLLECTION_HOTSPOTS)
            .orderBy("riskScore", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                val hotspots = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { data ->
                        val parsed = AccidentHotspot.fromMap(data)
                        if (parsed.hotspotId.isBlank()) parsed.copy(hotspotId = doc.id) else parsed
                    }
                }
                _hotspotsState.value = hotspots
            }
    }

    private fun buildFallbackAlertFromRequest(
        request: EmergencyDispatchRequest,
        alertId: String,
        geohash: String,
        resultMap: Map<String, Any?>
    ): EmergencyAlert {
        val approx = EmergencyDispatchCalculator.obfuscateCoordinates(request.latitude, request.longitude)
        val now = System.currentTimeMillis()
        val hospitalId = resultMap["assignedHospitalId"]?.toString().orEmpty()
        val hospitalName = resultMap["assignedHospitalName"]?.toString().orEmpty()
        val distanceKm = (resultMap["nearestHospitalDistanceKm"] as? Number)?.toDouble() ?: 0.0
        val notifiedCount = (resultMap["nearbyNotifiedUserCount"] as? Number)?.toInt() ?: 0
        return EmergencyAlert(
            alertId = alertId,
            driverUid = request.driverUid,
            driverName = request.driverName,
            driverPhone = request.driverPhone,
            emergencyContactPhone = request.emergencyContactPhone,
            bloodGroup = request.bloodGroup,
            vehicleId = request.vehicleId,
            vehicleModel = request.vehicleModel,
            vehiclePlate = request.vehiclePlate,
            vehicleType = request.vehicleType,
            vehicleColor = request.vehicleColor,
            triggerSource = request.triggerSource.name,
            speedBeforeDropKmh = request.speedBeforeDropKmh,
            speedAfterDropKmh = request.speedAfterDropKmh,
            latitude = request.latitude,
            longitude = request.longitude,
            geohash = geohash,
            approxLatitude = approx.latitude,
            approxLongitude = approx.longitude,
            status = if (hospitalId.isNotBlank()) AlertStatus.DISPATCHED.name else AlertStatus.CREATED.name,
            assignedHospitalId = hospitalId,
            assignedHospitalName = hospitalName,
            assignedHospitalDistanceKm = distanceKm,
            notifiedUserCount = notifiedCount,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
    }

    private fun buildSeededProviders(): List<EmergencyProvider> {
        val baseTime = 1_735_000_000_000L
        return listOf(
            EmergencyProvider(
                providerId = "prov-manipal-orr",
                ownerUid = "owner-manipal-1",
                name = "Manipal Hospital Old Airport Road",
                providerType = ProviderType.HOSPITAL.name,
                contactNumber = "+91-80-2502-4444",
                email = "trauma@manipalhospitals.example",
                address = "98 HAL Old Airport Rd, Bengaluru 560017",
                latitude = 12.9592,
                longitude = 77.6480,
                geohash = GeoHashHelper.encode(12.9592, 77.6480, 9),
                availableServices = listOf("Level-1 Trauma", "ICU", "24x7 Ambulance", "Blood Bank"),
                verificationStatus = VerificationStatus.VERIFIED.name,
                isAvailable24x7 = true,
                createdAtEpochMs = baseTime,
                updatedAtEpochMs = baseTime
            ),
            EmergencyProvider(
                providerId = "prov-stjohns-koramangala",
                ownerUid = "owner-stjohns-1",
                name = "St. John's Medical College Hospital",
                providerType = ProviderType.HOSPITAL.name,
                contactNumber = "+91-80-2206-5000",
                email = "er@stjohns.example",
                address = "Sarjapur Main Rd, Koramangala, Bengaluru 560034",
                latitude = 12.9296,
                longitude = 77.6203,
                geohash = GeoHashHelper.encode(12.9296, 77.6203, 9),
                availableServices = listOf("Emergency Care", "Orthopedics", "Neurotrauma", "Blood Bank"),
                verificationStatus = VerificationStatus.VERIFIED.name,
                isAvailable24x7 = true,
                createdAtEpochMs = baseTime,
                updatedAtEpochMs = baseTime
            ),
            EmergencyProvider(
                providerId = "prov-apollo-bannerghatta",
                ownerUid = "owner-apollo-1",
                name = "Apollo Hospital Bannerghatta",
                providerType = ProviderType.HOSPITAL.name,
                contactNumber = "+91-80-2630-4050",
                email = "dispatch@apollobangalore.example",
                address = "154/11 Bannerghatta Rd, Bengaluru 560076",
                latitude = 12.8958,
                longitude = 77.5988,
                geohash = GeoHashHelper.encode(12.8958, 77.5988, 9),
                availableServices = listOf("Trauma Center", "Cardiac ICU", "Helipad Transfer"),
                verificationStatus = VerificationStatus.VERIFIED.name,
                isAvailable24x7 = true,
                createdAtEpochMs = baseTime,
                updatedAtEpochMs = baseTime
            ),
            EmergencyProvider(
                providerId = "prov-rapid-ems-indiranagar",
                ownerUid = "owner-ems-1",
                name = "Evati Rapid ALS Ambulance Fleet",
                providerType = ProviderType.AMBULANCE.name,
                contactNumber = "+91-80-4112-1080",
                email = "fleet@rapidems.example",
                address = "100 Feet Rd, Indiranagar, Bengaluru 560038",
                latitude = 12.9784,
                longitude = 77.6408,
                geohash = GeoHashHelper.encode(12.9784, 77.6408, 9),
                availableServices = listOf("ALS Ambulance", "Oxygen Support", "Paramedic Crew"),
                verificationStatus = VerificationStatus.VERIFIED.name,
                isAvailable24x7 = true,
                createdAtEpochMs = baseTime,
                updatedAtEpochMs = baseTime
            ),
            EmergencyProvider(
                providerId = "prov-highway-assist-ecity",
                ownerUid = "owner-tow-1",
                name = "Southern Highway Tow & Recovery",
                providerType = ProviderType.REPAIR_SHOP.name,
                contactNumber = "+91-80-4890-2211",
                email = "assist@highwaytow.example",
                address = "Hosur Rd, Electronic City Phase 1, Bengaluru 560100",
                latitude = 12.8452,
                longitude = 77.6602,
                geohash = GeoHashHelper.encode(12.8452, 77.6602, 9),
                availableServices = listOf("Flatbed Tow", "Battery Jumpstart", "Accident Recovery"),
                verificationStatus = VerificationStatus.VERIFIED.name,
                isAvailable24x7 = true,
                createdAtEpochMs = baseTime,
                updatedAtEpochMs = baseTime
            ),
            EmergencyProvider(
                providerId = "prov-hebbal-trauma-pending",
                ownerUid = "owner-pending-1",
                name = "North Corridor Trauma Clinic",
                providerType = ProviderType.HOSPITAL.name,
                contactNumber = "+91-80-2333-9100",
                email = "intake@northcorridor.example",
                address = "Bellary Rd, Hebbal, Bengaluru 560024",
                latitude = 13.0358,
                longitude = 77.5970,
                geohash = GeoHashHelper.encode(13.0358, 77.5970, 9),
                availableServices = listOf("Emergency Stabilization", "X-Ray"),
                verificationStatus = VerificationStatus.PENDING.name,
                isAvailable24x7 = false,
                createdAtEpochMs = baseTime,
                updatedAtEpochMs = baseTime
            )
        )
    }

    private fun buildSeededNearbyUsers(): List<NearbyUserCandidate> = listOf(
        NearbyUserCandidate(
            uid = "nearby-driver-1",
            latitude = 12.9610,
            longitude = 77.6440,
            isJourneyActive = true,
            acceptsProximityAlerts = true
        ),
        NearbyUserCandidate(
            uid = "nearby-driver-2",
            latitude = 12.9550,
            longitude = 77.6510,
            isJourneyActive = true,
            acceptsProximityAlerts = true
        ),
        NearbyUserCandidate(
            uid = "nearby-driver-opted-out",
            latitude = 12.9585,
            longitude = 77.6465,
            isJourneyActive = true,
            acceptsProximityAlerts = false
        )
    )

    private fun buildSeededActiveAlerts(): List<EmergencyAlert> {
        val now = System.currentTimeMillis()
        val lat1 = 12.9175
        val lon1 = 77.6228
        val approx1 = EmergencyDispatchCalculator.obfuscateCoordinates(lat1, lon1)
        return listOf(
            EmergencyAlert(
                alertId = "demo-alert-silkboard",
                driverUid = "driver-arjun-01",
                driverName = "Arjun Rao",
                driverPhone = "+91-98450-11223",
                emergencyContactPhone = "+91-98450-99887",
                bloodGroup = "O+",
                vehicleId = "veh-ka01-4421",
                vehicleModel = "Hyundai Creta",
                vehiclePlate = "KA-01-MJ-4421",
                vehicleType = "SUV",
                vehicleColor = "White",
                triggerSource = TriggerSource.AUTO_TIMER_EXPIRED.name,
                speedBeforeDropKmh = 68.0,
                speedAfterDropKmh = 0.0,
                latitude = lat1,
                longitude = lon1,
                geohash = GeoHashHelper.encode(lat1, lon1, 9),
                approxLatitude = approx1.latitude,
                approxLongitude = approx1.longitude,
                status = AlertStatus.DISPATCHED.name,
                assignedHospitalId = "prov-stjohns-koramangala",
                assignedHospitalName = "St. John's Medical College Hospital",
                assignedHospitalDistanceKm = 1.37,
                notifiedUserCount = 3,
                createdAtEpochMs = now - 180_000L,
                updatedAtEpochMs = now - 120_000L
            )
        )
    }

    private fun buildSeededDispatchLogs(): List<DispatchLogEntry> {
        val now = System.currentTimeMillis()
        return listOf(
            DispatchLogEntry(
                logId = "demo-log-1",
                alertId = "demo-alert-silkboard",
                eventType = "HOSPITAL_DISPATCHED",
                targetProviderId = "prov-stjohns-koramangala",
                targetProviderName = "St. John's Medical College Hospital",
                distanceKm = 1.37,
                notifiedUserCount = 3,
                actorUid = "system-dispatch",
                details = "Auto-routed crash telemetry to St. John's Medical College Hospital (1.37 km) and sent 3 proximity alerts.",
                createdAtEpochMs = now - 120_000L
            )
        )
    }

    private fun buildSeededHotspots(): List<AccidentHotspot> {
        val now = System.currentTimeMillis()
        val rawSpots = listOf(
            Triple(12.9177, 77.6238, 11), // Silk Board Junction - CRITICAL
            Triple(12.9562, 77.7010, 7),  // Marathahalli Bridge - HIGH
            Triple(13.0358, 77.5970, 4)   // Hebbal Flyover - MODERATE
        )
        return rawSpots.map { (lat, lon, count) ->
            val hash = GeoHashHelper.encode(lat, lon, precision = 6)
            val bounds = GeoHashHelper.decodeBounds(hash)
            AccidentHotspot(
                hotspotId = hash,
                geohash = hash,
                centerLatitude = bounds.centerLat,
                centerLongitude = bounds.centerLon,
                incidentCount = count,
                riskLevel = EmergencyDispatchCalculator.calculateRiskLevel(count).name,
                riskScore = EmergencyDispatchCalculator.calculateRiskScore(count),
                lastIncidentAtEpochMs = now - 3_600_000L,
                updatedAtEpochMs = now
            )
        }
    }

    companion object {
        private const val COLLECTION_PROVIDERS = "emergency_providers"
        private const val COLLECTION_ALERTS = "emergency_alerts"
        private const val COLLECTION_DISPATCH_LOGS = "dispatch_logs"
        private const val COLLECTION_HOTSPOTS = "accident_hotspots"
        private const val COLLECTION_USER_LOCATIONS = "user_locations"
        private const val CALLABLE_DISPATCH_ALERT = "dispatchEmergencyAlert"
        private const val CALLABLE_UPDATE_ALERT_STATUS = "updateAlertStatus"
        private const val PROXIMITY_RADIUS_KM = 10.0

        private const val PREFS_NAME = "evati_part3_fcm_prefs"
        private const val KEY_FCM_TOKEN = "fcm_token"

        /**
         * Persists the latest FCM registration token locally for location sync and dispatch payloads.
         */
        fun cacheFcmToken(context: Context, token: String) {
            if (token.isBlank()) return
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_FCM_TOKEN, token)
                .apply()
        }
    }
}
