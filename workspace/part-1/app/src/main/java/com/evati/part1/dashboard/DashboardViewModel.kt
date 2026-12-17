package com.evati.part1.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.evati.part1.auth.AuthSession
import com.evati.part1.contract.JourneyLifecycleListener
import com.evati.part1.history.JourneyMetricsCalculator
import com.evati.part1.history.JourneyRepository
import com.evati.part1.model.DriverProfile
import com.evati.part1.model.JourneyOutcome
import com.evati.part1.model.JourneyRecord
import com.evati.part1.model.SafetyOverview
import com.evati.part1.model.SafetyState
import com.evati.part1.model.Vehicle
import com.evati.part1.model.VehicleType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class DashboardUiState(
    val isLoading: Boolean = false,
    val session: AuthSession? = null,
    val profile: DriverProfile? = null,
    val vehicles: List<Vehicle> = emptyList(),
    val activeVehicle: Vehicle? = null,
    val safetyOverview: SafetyOverview = SafetyOverview(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class DashboardViewModel(
    private val driverRepository: DriverRepository,
    private val journeyRepository: JourneyRepository,
    private val lifecycleListener: JourneyLifecycleListener? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val safetyFlow = MutableStateFlow(SafetyOverview())
    private var loadedUid: String? = null

    init {
        viewModelScope.launch {
            combine(
                driverRepository.profileState,
                driverRepository.vehiclesState,
                safetyFlow,
            ) { profile, vehicles, safety ->
                val activeVehicle = vehicles.firstOrNull { it.vehicleId == profile?.activeVehicleId }
                    ?: vehicles.firstOrNull { it.isActive }
                    ?: vehicles.firstOrNull()
                Triple(profile, vehicles, Pair(activeVehicle, safety))
            }.collect { (profile, vehicles, pair) ->
                _uiState.update {
                    it.copy(
                        profile = profile,
                        vehicles = vehicles,
                        activeVehicle = pair.first,
                        safetyOverview = pair.second,
                    )
                }
            }
        }
    }

    fun bindSession(session: AuthSession?) {
        if (session == null) {
            loadedUid = null
            driverRepository.clearSessionCache()
            safetyFlow.value = SafetyOverview()
            _uiState.update { DashboardUiState() }
            return
        }
        if (loadedUid == session.uid) return
        loadedUid = session.uid

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, session = session, errorMessage = null) }
            val result = driverRepository.loadDriverData(session)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    errorMessage = result.exceptionOrNull()?.localizedMessage,
                )
            }
        }
    }

    fun toggleJourneyMode() {
        val currentSafety = safetyFlow.value
        val session = _uiState.value.session ?: return
        val vehicle = _uiState.value.activeVehicle

        if (currentSafety.safetyState == SafetyState.IDLE) {
            val newJourneyId = "jny-${UUID.randomUUID().toString().take(8)}"
            val startedAt = System.currentTimeMillis()
            safetyFlow.value = currentSafety.copy(
                safetyState = SafetyState.JOURNEY_ACTIVE,
                activeJourneyId = newJourneyId,
                activeJourneyStartedAtMs = startedAt,
            )
            lifecycleListener?.onJourneyModeActivated(
                journeyId = newJourneyId,
                driverUid = session.uid,
                vehicleId = vehicle?.vehicleId.orEmpty(),
            )
            _uiState.update {
                it.copy(statusMessage = "Journey Mode activated. Ready for background GPS monitoring.")
            }
        } else {
            val journeyId = currentSafety.activeJourneyId ?: "jny-${UUID.randomUUID().toString().take(8)}"
            val startedAt = currentSafety.activeJourneyStartedAtMs ?: System.currentTimeMillis()
            val endedAt = System.currentTimeMillis()
            val durationMin = JourneyMetricsCalculator.computeDurationMinutes(startedAt, endedAt)
            val vehicleLabel = if (vehicle != null) "${vehicle.model} • ${vehicle.plateNumber}" else "Unassigned Vehicle"

            val record = JourneyRecord(
                journeyId = journeyId,
                driverUid = session.uid,
                vehicleId = vehicle?.vehicleId.orEmpty(),
                vehicleLabel = vehicleLabel,
                startLocationName = "Journey Start (GPS hook: Part 2)",
                endLocationName = "Journey End (GPS hook: Part 2)",
                startedAtEpochMs = startedAt,
                endedAtEpochMs = endedAt,
                distanceKm = 0.0,
                durationMinutes = durationMin,
                avgSpeedKmh = currentSafety.currentSpeedKmh,
                maxSpeedKmh = currentSafety.currentSpeedKmh,
                status = JourneyOutcome.COMPLETED,
                syncedToCloud = false,
            )

            viewModelScope.launch {
                journeyRepository.saveCompletedJourney(record)
            }
            lifecycleListener?.onJourneyModeStopped(journeyId)
            safetyFlow.value = SafetyOverview(gpsReady = currentSafety.gpsReady)
            _uiState.update {
                it.copy(statusMessage = "Journey ended ($durationMin min) and saved to Journey History.")
            }
        }
    }

    fun updateProfile(
        fullName: String,
        phoneNumber: String,
        emergencyContactName: String,
        emergencyContactPhone: String,
        bloodGroup: String,
        licenseNumber: String,
    ) {
        val current = _uiState.value.profile ?: return
        val session = _uiState.value.session ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val result = driverRepository.saveProfile(
                profile = current.copy(
                    fullName = fullName.trim(),
                    phoneNumber = phoneNumber.trim(),
                    emergencyContactName = emergencyContactName.trim(),
                    emergencyContactPhone = emergencyContactPhone.trim(),
                    bloodGroup = bloodGroup.trim().uppercase(),
                    licenseNumber = licenseNumber.trim().uppercase(),
                ),
                isPreviewDemo = session.isPreviewDemo,
            )
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isLoading = false, statusMessage = "Driver profile updated.")
                } else {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.localizedMessage ?: "Failed to save profile.",
                    )
                }
            }
        }
    }

    fun addOrUpdateVehicle(
        model: String,
        plateNumber: String,
        vehicleType: VehicleType,
        color: String,
        makeActive: Boolean,
    ) {
        val session = _uiState.value.session ?: return
        if (model.isBlank() || plateNumber.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Vehicle model and plate number are required.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            val result = driverRepository.saveVehicle(
                vehicle = Vehicle(
                    driverUid = session.uid,
                    model = model,
                    plateNumber = plateNumber,
                    vehicleType = vehicleType,
                    color = color,
                    isActive = makeActive,
                ),
                isPreviewDemo = session.isPreviewDemo,
            )
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isLoading = false, statusMessage = "Vehicle saved.")
                } else {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.localizedMessage ?: "Failed to save vehicle.",
                    )
                }
            }
        }
    }

    fun selectActiveVehicle(vehicleId: String) {
        val session = _uiState.value.session ?: return
        viewModelScope.launch {
            driverRepository.setActiveVehicle(session.uid, vehicleId, session.isPreviewDemo)
            _uiState.update { it.copy(statusMessage = "Active vehicle updated.") }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    class Factory(
        private val driverRepository: DriverRepository,
        private val journeyRepository: JourneyRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DashboardViewModel(driverRepository, journeyRepository) as T
    }
}
