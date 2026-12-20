package com.evati.map

import com.evati.alerts.EmergencyDispatchCalculator
import com.evati.contract.EmergencyDispatchGateway
import com.evati.contract.LiveDriverLocationFeed
import com.evati.contract.SafetyMapConstants
import com.evati.contract.SafetyMapDataFeed
import com.evati.layers.SafetyGeoJsonBuilder
import com.evati.model.AccidentHotspot
import com.evati.model.EmergencyAlert
import com.evati.model.EmergencyProvider
import com.evati.model.HotspotPoint
import com.evati.model.IncidentSeverity
import com.evati.model.MapServicePin
import com.evati.model.ProviderType
import com.evati.model.RecentIncidentPin
import com.evati.model.ServiceCategory
import com.evati.model.TriggerSource
import com.evati.model.VerificationStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Locale

/**
 * Bridges [EmergencyDispatchGateway] Firestore streams and [LiveDriverLocationFeed] into
 * [SafetyMapDataFeed] for the 100 km Safety Map.
 *
 * Throttles center coordinate changes by at least 5.0 km before re-subscribing Firestore
 * streams, maps [ProviderType.REPAIR_SHOP] to [ServiceCategory.SHOP], and reads privacy-preserving
 * obfuscated coordinates (`approxLatitude` / `approxLongitude`) for public incident pins.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreSafetyMapDataFeed(
    private val dispatchGateway: EmergencyDispatchGateway,
    locationFeed: LiveDriverLocationFeed,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : SafetyMapDataFeed {

    private val centerFlow: Flow<Pair<Double, Double>> = locationFeed.locationUpdates
        .map { update ->
            if (update != null) update.latitude to update.longitude
            else DEFAULT_CENTER_LAT to DEFAULT_CENTER_LNG
        }
        .distinctUntilChanged { old, new ->
            SafetyGeoJsonBuilder.haversineDistanceKm(
                old.first,
                old.second,
                new.first,
                new.second,
            ) < CENTER_REQUERY_THRESHOLD_KM
        }

    override val verifiedProviders: StateFlow<List<MapServicePin>> = centerFlow
        .flatMapLatest { (lat, lng) ->
            dispatchGateway.observeVerifiedProvidersNear(
                latitude = lat,
                longitude = lng,
                radiusKm = SafetyMapConstants.SAFETY_MAP_COVERAGE_KM,
            )
        }
        .map { providers -> providers.map { it.toMapServicePin() } }
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    override val hotspots: StateFlow<List<HotspotPoint>> = centerFlow
        .flatMapLatest { (lat, lng) ->
            dispatchGateway.observeHotspotsNear(
                latitude = lat,
                longitude = lng,
                radiusKm = SafetyMapConstants.SAFETY_MAP_COVERAGE_KM,
            )
        }
        .map { items -> items.map { it.toHotspotPoint() } }
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    override val recentIncidents: StateFlow<List<RecentIncidentPin>> = centerFlow
        .flatMapLatest { (lat, lng) ->
            dispatchGateway.observeActiveAlertsNear(
                latitude = lat,
                longitude = lng,
                radiusKm = SafetyMapConstants.SAFETY_MAP_COVERAGE_KM,
            )
        }
        .map { alerts -> alerts.map { it.toRecentIncidentPin() } }
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private fun EmergencyProvider.toMapServicePin(): MapServicePin {
        val category = when (providerTypeEnum()) {
            ProviderType.HOSPITAL -> ServiceCategory.HOSPITAL
            ProviderType.AMBULANCE -> ServiceCategory.AMBULANCE
            ProviderType.REPAIR_SHOP -> ServiceCategory.SHOP
            ProviderType.EMERGENCY_SERVICE -> ServiceCategory.EMERGENCY_SERVICE
        }
        return MapServicePin(
            id = providerId,
            name = name,
            category = category,
            latitude = latitude,
            longitude = longitude,
            contactNumber = contactNumber,
            servicesOffered = availableServices,
            address = address,
            verified = verificationStatusEnum() == VerificationStatus.VERIFIED,
        )
    }

    private fun AccidentHotspot.toHotspotPoint(): HotspotPoint {
        val synthesizedLabel = if (geohash.isNotBlank()) {
            "Hotspot Cell ${geohash.uppercase(Locale.US)}"
        } else {
            String.format(Locale.US, "Zone %.2f, %.2f", centerLatitude, centerLongitude)
        }
        return HotspotPoint(
            id = hotspotId.ifBlank { geohash },
            latitude = centerLatitude,
            longitude = centerLongitude,
            incidentCount = incidentCount,
            riskScore = riskScore,
            areaLabel = synthesizedLabel,
            lastUpdatedMs = lastIncidentAtEpochMs.takeIf { it > 0L } ?: updatedAtEpochMs,
        )
    }

    private fun EmergencyAlert.toRecentIncidentPin(): RecentIncidentPin {
        val hasApprox = approxLatitude != 0.0 || approxLongitude != 0.0
        val obfuscated = if (hasApprox) {
            approxLatitude to approxLongitude
        } else {
            val approx = EmergencyDispatchCalculator.obfuscateCoordinates(latitude, longitude)
            approx.latitude to approx.longitude
        }
        val title = when (triggerSourceEnum()) {
            TriggerSource.AUTO_TIMER_EXPIRED -> "Crash Alert Reported"
            TriggerSource.MANUAL_SOS -> "Emergency SOS Alert"
        }
        val description = buildString {
            append("Status: ${statusEnum().displayName}")
            if (assignedHospitalName.isNotBlank()) {
                append(" • Responder: $assignedHospitalName")
            }
        }
        val severity = when (triggerSourceEnum()) {
            TriggerSource.AUTO_TIMER_EXPIRED -> IncidentSeverity.CRITICAL
            TriggerSource.MANUAL_SOS -> IncidentSeverity.HIGH
        }
        return RecentIncidentPin(
            id = alertId,
            title = title,
            description = description,
            latitude = obfuscated.first,
            longitude = obfuscated.second,
            reportedAtMs = createdAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            severity = severity,
        )
    }

    private companion object {
        const val DEFAULT_CENTER_LAT = 12.9716
        const val DEFAULT_CENTER_LNG = 77.5946
        const val CENTER_REQUERY_THRESHOLD_KM = 5.0
    }
}
