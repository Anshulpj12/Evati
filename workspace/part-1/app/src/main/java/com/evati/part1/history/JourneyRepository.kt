package com.evati.part1.history

import android.content.Context
import com.evati.part1.contract.JourneyHistorySink
import com.evati.part1.model.JourneyOutcome
import com.evati.part1.model.JourneyRecord
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.math.max

data class JourneyHistorySummary(
    val totalTrips: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val totalDurationMinutes: Long = 0L,
    val peakSpeedKmh: Double = 0.0,
)

object JourneyMetricsCalculator {
    fun summarize(records: List<JourneyRecord>): JourneyHistorySummary {
        if (records.isEmpty()) return JourneyHistorySummary()
        return JourneyHistorySummary(
            totalTrips = records.size,
            totalDistanceKm = records.sumOf { it.distanceKm },
            totalDurationMinutes = records.sumOf { it.durationMinutes },
            peakSpeedKmh = records.maxOf { it.maxSpeedKmh },
        )
    }

    fun computeDurationMinutes(startedAtMs: Long, endedAtMs: Long): Long {
        if (endedAtMs <= startedAtMs) return 1L
        return max(1L, (endedAtMs - startedAtMs) / 60_000L)
    }
}

interface JourneyRepository : JourneyHistorySink {
    fun observeJourneyHistory(driverUid: String): Flow<List<JourneyRecord>>
    suspend fun syncFromCloud(driverUid: String): Result<Unit>
    suspend fun seedDemoHistoryIfEmpty(driverUid: String, vehicleId: String, vehicleLabel: String)
}

/**
 * Offline-first Journey History repository backed by Room and synced to Cloud Firestore.
 */
class HybridJourneyRepository(
    context: Context,
    private val journeyDao: JourneyDao,
) : JourneyRepository {

    private val firestore: FirebaseFirestore? =
        if (FirebaseApp.getApps(context).isNotEmpty()) FirebaseFirestore.getInstance() else null

    override fun observeJourneyHistory(driverUid: String): Flow<List<JourneyRecord>> =
        journeyDao.observeJourneys(driverUid).map { list -> list.map { it.toDomain() } }

    override suspend fun saveCompletedJourney(record: JourneyRecord) {
        val localFirst = record.copy(syncedToCloud = false)
        journeyDao.upsert(JourneyEntity.fromDomain(localFirst))

        val db = firestore ?: return
        runCatching {
            val cloudRecord = localFirst.copy(syncedToCloud = true)
            db.collection("journeys")
                .document(cloudRecord.journeyId)
                .set(cloudRecord)
                .await()
            journeyDao.markSynced(cloudRecord.journeyId)
        }
    }

    override suspend fun syncFromCloud(driverUid: String): Result<Unit> {
        val db = firestore ?: return Result.success(Unit)
        return runCatching {
            val snapshot = db.collection("journeys")
                .whereEqualTo("driverUid", driverUid)
                .orderBy("startedAtEpochMs", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()
            val entities = snapshot.toObjects(JourneyRecord::class.java)
                .map { JourneyEntity.fromDomain(it.copy(syncedToCloud = true)) }
            if (entities.isNotEmpty()) {
                journeyDao.upsertAll(entities)
            }
        }
    }

    override suspend fun seedDemoHistoryIfEmpty(
        driverUid: String,
        vehicleId: String,
        vehicleLabel: String,
    ) {
        if (journeyDao.countForDriver(driverUid) > 0) return
        val now = System.currentTimeMillis()
        val sampleTrips = listOf(
            JourneyRecord(
                journeyId = "demo-trip-1",
                driverUid = driverUid,
                vehicleId = vehicleId,
                vehicleLabel = vehicleLabel,
                startLocationName = "Guindy Industrial Estate, Chennai",
                startLat = 13.0067,
                startLng = 80.2206,
                endLocationName = "Tambaram Bypass, Chennai",
                endLat = 12.9249,
                endLng = 80.1000,
                startedAtEpochMs = now - 86_400_000L,
                endedAtEpochMs = now - 84_000_000L,
                distanceKm = 21.4,
                durationMinutes = 40L,
                avgSpeedKmh = 48.5,
                maxSpeedKmh = 78.0,
                status = JourneyOutcome.COMPLETED,
                syncedToCloud = false,
            ),
            JourneyRecord(
                journeyId = "demo-trip-2",
                driverUid = driverUid,
                vehicleId = vehicleId,
                vehicleLabel = vehicleLabel,
                startLocationName = "OMR Navalur, Chennai",
                startLat = 12.8459,
                startLng = 80.2265,
                endLocationName = "Mahabalipuram ECR, TN",
                endLat = 12.6208,
                endLng = 80.1945,
                startedAtEpochMs = now - 172_800_000L,
                endedAtEpochMs = now - 169_500_000L,
                distanceKm = 34.8,
                durationMinutes = 55L,
                avgSpeedKmh = 62.0,
                maxSpeedKmh = 92.0,
                status = JourneyOutcome.COMPLETED,
                syncedToCloud = false,
            ),
        )
        journeyDao.upsertAll(sampleTrips.map { JourneyEntity.fromDomain(it) })
    }
}
