package com.evati.dashboard

import android.content.Context
import com.evati.auth.AuthSession
import com.evati.contract.DriverAlertContextProvider
import com.evati.model.DriverProfile
import com.evati.model.Vehicle
import com.evati.model.VehicleType
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

interface DriverRepository : DriverAlertContextProvider {
    val profileState: StateFlow<DriverProfile?>
    val vehiclesState: StateFlow<List<Vehicle>>

    suspend fun loadDriverData(session: AuthSession): Result<Unit>
    suspend fun saveProfile(profile: DriverProfile, isPreviewDemo: Boolean): Result<DriverProfile>
    suspend fun saveVehicle(vehicle: Vehicle, isPreviewDemo: Boolean): Result<Vehicle>
    suspend fun setActiveVehicle(driverUid: String, vehicleId: String, isPreviewDemo: Boolean): Result<Unit>
    fun clearSessionCache()
}

class FirebaseDriverRepository(
    context: Context,
) : DriverRepository {

    private val firestore: FirebaseFirestore? =
        if (FirebaseApp.getApps(context).isNotEmpty()) FirebaseFirestore.getInstance() else null

    private val _profileState = MutableStateFlow<DriverProfile?>(null)
    override val profileState: StateFlow<DriverProfile?> = _profileState.asStateFlow()

    private val _vehiclesState = MutableStateFlow<List<Vehicle>>(emptyList())
    override val vehiclesState: StateFlow<List<Vehicle>> = _vehiclesState.asStateFlow()

    override fun getActiveDriverProfile(): DriverProfile? = _profileState.value

    override fun getActiveVehicle(): Vehicle? {
        val activeId = _profileState.value?.activeVehicleId
        return _vehiclesState.value.firstOrNull { it.vehicleId == activeId }
            ?: _vehiclesState.value.firstOrNull { it.isActive }
            ?: _vehiclesState.value.firstOrNull()
    }

    override suspend fun loadDriverData(session: AuthSession): Result<Unit> {
        val db = firestore
        if (session.isPreviewDemo || db == null) {
            seedDemoIfNeeded(session)
            return Result.success(Unit)
        }

        return runCatching {
            val driverDoc = db.collection("drivers").document(session.uid).get().await()
            val loadedProfile = driverDoc.toObject(DriverProfile::class.java)
                ?: DriverProfile(
                    uid = session.uid,
                    fullName = session.displayName.ifBlank { "Driver" },
                    email = session.email,
                    createdAtEpochMs = System.currentTimeMillis(),
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
            _profileState.value = loadedProfile

            val vehiclesSnapshot = db.collection("drivers")
                .document(session.uid)
                .collection("vehicles")
                .get()
                .await()
            _vehiclesState.value = vehiclesSnapshot.toObjects(Vehicle::class.java)
        }
    }

    override suspend fun saveProfile(profile: DriverProfile, isPreviewDemo: Boolean): Result<DriverProfile> {
        val updated = profile.copy(updatedAtEpochMs = System.currentTimeMillis())
        _profileState.value = updated
        val db = firestore
        if (isPreviewDemo || db == null) {
            return Result.success(updated)
        }
        return runCatching {
            db.collection("drivers")
                .document(updated.uid)
                .set(updated, SetOptions.merge())
                .await()
            updated
        }
    }

    override suspend fun saveVehicle(vehicle: Vehicle, isPreviewDemo: Boolean): Result<Vehicle> {
        val normalized = vehicle.copy(
            vehicleId = vehicle.vehicleId.ifBlank { UUID.randomUUID().toString() },
            plateNumber = vehicle.plateNumber.trim().uppercase(),
            model = vehicle.model.trim(),
            color = vehicle.color.trim(),
        )

        val currentList = _vehiclesState.value.toMutableList()
        val existingIdx = currentList.indexOfFirst { it.vehicleId == normalized.vehicleId }
        val shouldBecomeActive = normalized.isActive || currentList.isEmpty()
        val finalVehicle = normalized.copy(isActive = shouldBecomeActive)

        val nextList = if (shouldBecomeActive) {
            currentList.map { it.copy(isActive = false) }.toMutableList()
        } else {
            currentList
        }
        if (existingIdx >= 0) {
            nextList[existingIdx] = finalVehicle
        } else {
            nextList.add(finalVehicle)
        }
        _vehiclesState.value = nextList

        if (shouldBecomeActive) {
            _profileState.value = _profileState.value?.copy(
                activeVehicleId = finalVehicle.vehicleId,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
        }

        val db = firestore
        if (isPreviewDemo || db == null) {
            return Result.success(finalVehicle)
        }

        return runCatching {
            val driverRef = db.collection("drivers").document(finalVehicle.driverUid)
            driverRef.collection("vehicles")
                .document(finalVehicle.vehicleId)
                .set(finalVehicle)
                .await()
            if (shouldBecomeActive) {
                driverRef.set(mapOf("activeVehicleId" to finalVehicle.vehicleId), SetOptions.merge()).await()
            }
            finalVehicle
        }
    }

    override suspend fun setActiveVehicle(
        driverUid: String,
        vehicleId: String,
        isPreviewDemo: Boolean,
    ): Result<Unit> {
        _vehiclesState.value = _vehiclesState.value.map { v ->
            v.copy(isActive = v.vehicleId == vehicleId)
        }
        _profileState.value = _profileState.value?.copy(
            activeVehicleId = vehicleId,
            updatedAtEpochMs = System.currentTimeMillis(),
        )

        val db = firestore
        if (isPreviewDemo || db == null) {
            return Result.success(Unit)
        }

        return runCatching {
            val driverRef = db.collection("drivers").document(driverUid)
            val batch = db.batch()
            _vehiclesState.value.forEach { v ->
                val ref = driverRef.collection("vehicles").document(v.vehicleId)
                batch.set(ref, mapOf("isActive" to (v.vehicleId == vehicleId)), SetOptions.merge())
            }
            batch.commit().await()
            driverRef.set(mapOf("activeVehicleId" to vehicleId), SetOptions.merge()).await()
        }
    }

    override fun clearSessionCache() {
        _profileState.value = null
        _vehiclesState.value = emptyList()
    }

    private fun seedDemoIfNeeded(session: AuthSession) {
        if (_profileState.value?.uid == session.uid) return
        val demoVehicle = Vehicle(
            vehicleId = "demo-vehicle-01",
            driverUid = session.uid,
            model = "Hyundai i20",
            plateNumber = "TN-09-AB-1234",
            vehicleType = VehicleType.CAR,
            color = "Silver",
            isActive = true,
        )
        _vehiclesState.value = listOf(demoVehicle)
        _profileState.value = DriverProfile(
            uid = session.uid,
            fullName = session.displayName.ifBlank { "Demo Driver" },
            email = session.email,
            phoneNumber = "+91 9876543210",
            emergencyContactName = "Family Emergency",
            emergencyContactPhone = "+91 9876501234",
            bloodGroup = "O+",
            licenseNumber = "TN09-2023-004128",
            activeVehicleId = demoVehicle.vehicleId,
            createdAtEpochMs = System.currentTimeMillis(),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }
}
