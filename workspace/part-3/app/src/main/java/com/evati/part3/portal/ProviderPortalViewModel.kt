package com.evati.part3.portal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.evati.part3.alerts.EmergencyDispatchRepository
import com.evati.part3.contract.EmergencyDispatchOutcome
import com.evati.part3.contract.EmergencyDispatchRequest
import com.evati.part3.model.AccidentHotspot
import com.evati.part3.model.AlertStatus
import com.evati.part3.model.DispatchLogEntry
import com.evati.part3.model.EmergencyAlert
import com.evati.part3.model.EmergencyProvider
import com.evati.part3.model.ProviderType
import com.evati.part3.model.TriggerSource
import com.evati.part3.model.VerificationStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Immutable UI state for the Evati Hospital & Emergency Service Provider Portal.
 */
data class ProviderPortalUiState(
    val isFirebaseConfigured: Boolean = false,
    val currentProvider: EmergencyProvider? = null,
    val providersDirectory: List<EmergencyProvider> = emptyList(),
    val incomingAlerts: List<EmergencyAlert> = emptyList(),
    val dispatchLogs: List<DispatchLogEntry> = emptyList(),
    val hotspots: List<AccidentHotspot> = emptyList(),
    val lastDispatchOutcome: EmergencyDispatchOutcome? = null,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

private data class PortalTransientState(
    val lastDispatchOutcome: EmergencyDispatchOutcome? = null,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

/**
 * ViewModel coordinating provider registration/verification, 24x7 availability, incoming
 * emergency alerts, dispatch audit logs, hotspots, and simulated SOS dispatch testing.
 */
class ProviderPortalViewModel(
    private val providerRepository: ProviderVerificationRepository,
    private val dispatchRepository: EmergencyDispatchRepository,
) : ViewModel() {

    private val transientState = MutableStateFlow(PortalTransientState())

    val uiState: StateFlow<ProviderPortalUiState> = combine(
        providerRepository.currentProviderState,
        providerRepository.providersDirectoryState,
        dispatchRepository.activeAlertsState,
        dispatchRepository.recentDispatchLogsState,
        dispatchRepository.hotspotsState,
        transientState,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val currentProvider = values[0] as EmergencyProvider?
        @Suppress("UNCHECKED_CAST")
        val directory = values[1] as List<EmergencyProvider>
        @Suppress("UNCHECKED_CAST")
        val alerts = values[2] as List<EmergencyAlert>
        @Suppress("UNCHECKED_CAST")
        val logs = values[3] as List<DispatchLogEntry>
        @Suppress("UNCHECKED_CAST")
        val hotspots = values[4] as List<AccidentHotspot>
        val transient = values[5] as PortalTransientState

        ProviderPortalUiState(
            isFirebaseConfigured = providerRepository.isFirebaseConfigured,
            currentProvider = currentProvider,
            providersDirectory = directory,
            incomingAlerts = alerts,
            dispatchLogs = logs,
            hotspots = hotspots,
            lastDispatchOutcome = transient.lastDispatchOutcome,
            isLoading = transient.isLoading,
            statusMessage = transient.statusMessage,
            errorMessage = transient.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProviderPortalUiState(
            isFirebaseConfigured = providerRepository.isFirebaseConfigured,
        ),
    )

    init {
        viewModelScope.launch {
            providerRepository.loadInitialDemoOrCloudState()
        }
    }

    /**
     * Validates inputs and registers a new emergency provider with `PENDING` verification status.
     */
    fun registerProvider(
        name: String,
        providerType: ProviderType,
        contactNumber: String,
        email: String,
        address: String,
        latitudeText: String,
        longitudeText: String,
        availableServices: List<String>,
        isAvailable24x7: Boolean,
        onRegistered: () -> Unit = {},
    ) {
        val lat = latitudeText.trim().toDoubleOrNull()
        val lon = longitudeText.trim().toDoubleOrNull()
        val validationError = ProviderFormValidator.validateAll(
            name = name,
            contactNumber = contactNumber,
            email = email,
            address = address,
            latitude = lat,
            longitude = lon,
            availableServices = availableServices,
        )
        if (validationError != null) {
            transientState.update {
                it.copy(errorMessage = validationError, statusMessage = null)
            }
            return
        }

        viewModelScope.launch {
            transientState.update {
                it.copy(isLoading = true, errorMessage = null, statusMessage = null)
            }
            val result = providerRepository.registerProvider(
                name = name,
                providerType = providerType,
                contactNumber = contactNumber,
                email = email,
                address = address,
                latitude = lat!!,
                longitude = lon!!,
                availableServices = availableServices,
                isAvailable24x7 = isAvailable24x7,
            )
            result.onSuccess { provider ->
                transientState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "${provider.name} registered (${provider.verificationStatusEnum().displayName}). Geohash: ${provider.geohash}",
                        errorMessage = null,
                    )
                }
                onRegistered()
            }.onFailure { err ->
                transientState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Provider registration failed.",
                    )
                }
            }
        }
    }

    /**
     * Toggles the current provider's 24x7 emergency dispatch availability flag.
     */
    fun toggleAvailability24x7() {
        val provider = providerRepository.currentProviderState.value ?: return
        val nextAvailable = !provider.isAvailable24x7
        viewModelScope.launch {
            transientState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = providerRepository.setAvailability24x7(provider.providerId, nextAvailable)
            result.onSuccess {
                transientState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = if (nextAvailable) {
                            "${provider.name} marked Available 24x7."
                        } else {
                            "${provider.name} marked Off-Peak / Limited Hours."
                        },
                    )
                }
            }.onFailure { err ->
                transientState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Could not update availability.",
                    )
                }
            }
        }
    }

    /**
     * Simulates admin verification (`PENDING -> VERIFIED`) in Offline Preview Demo Mode.
     */
    fun simulateDemoVerification(status: VerificationStatus = VerificationStatus.VERIFIED) {
        val provider = providerRepository.currentProviderState.value ?: return
        viewModelScope.launch {
            transientState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = providerRepository.simulateDemoVerification(provider.providerId, status)
            result.onSuccess {
                transientState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "${provider.name} verification updated to ${status.displayName} (Demo).",
                    )
                }
            }.onFailure { err ->
                transientState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Verification update failed.",
                    )
                }
            }
        }
    }

    /**
     * Updates an incoming emergency alert lifecycle status (`ACKNOWLEDGED`, `EN_ROUTE`, `RESOLVED`).
     */
    fun updateAlertStatus(alertId: String, status: AlertStatus) {
        val actorUid = providerRepository.currentProviderState.value?.ownerUid.orEmpty()
        viewModelScope.launch {
            transientState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = dispatchRepository.updateAlertStatus(
                alertId = alertId,
                status = status,
                actorUid = actorUid,
            )
            result.onSuccess {
                transientState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Alert $alertId updated to ${status.displayName}.",
                    )
                }
            }.onFailure { err ->
                transientState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Could not update alert status.",
                    )
                }
            }
        }
    }

    /**
     * Triggers a simulated crash/SOS dispatch with realistic driver phone, vehicle plate, and
     * speed-drop telemetry to demonstrate nearest verified hospital routing and nearby alert fan-out.
     */
    fun triggerTestSosDispatch(
        lat: Double,
        lon: Double,
        triggerSource: TriggerSource = TriggerSource.AUTO_TIMER_EXPIRED,
    ) {
        viewModelScope.launch {
            transientState.update {
                it.copy(isLoading = true, errorMessage = null, statusMessage = null)
            }
            val request = EmergencyDispatchRequest(
                driverUid = "demo-driver-sos-01",
                driverName = "Rohan Kulkarni",
                driverPhone = "+91-98801-44556",
                emergencyContactPhone = "+91-98801-00991",
                bloodGroup = "B+",
                vehicleId = "veh-ka05-9012",
                vehicleModel = "Tata Nexon EV",
                vehiclePlate = "KA-05-MN-9012",
                vehicleType = "SUV",
                vehicleColor = "Teal Blue",
                triggerSource = triggerSource,
                speedBeforeDropKmh = if (triggerSource == TriggerSource.AUTO_TIMER_EXPIRED) 84.0 else 52.0,
                speedAfterDropKmh = 0.0,
                latitude = lat,
                longitude = lon,
            )
            val result = dispatchRepository.dispatchEmergencyAlert(request)
            result.onSuccess { outcome ->
                val hospitalSummary = outcome.nearestHospital?.let { hosp ->
                    val dist = outcome.nearestHospitalDistanceKm?.let {
                        String.format("%.2f km", it)
                    } ?: "nearby"
                    "Dispatched to ${hosp.name} ($dist)"
                } ?: "Alert logged (no verified hospital within 100 km)"

                transientState.update {
                    it.copy(
                        isLoading = false,
                        lastDispatchOutcome = outcome,
                        statusMessage = "$hospitalSummary • ${outcome.nearbyNotifiedUserCount} nearby user(s) notified.",
                    )
                }
            }.onFailure { err ->
                transientState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "SOS dispatch failed.",
                    )
                }
            }
        }
    }

    /**
     * Clears transient status and error banners.
     */
    fun clearMessages() {
        transientState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    class Factory(
        private val providerRepository: ProviderVerificationRepository,
        private val dispatchRepository: EmergencyDispatchRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProviderPortalViewModel(
                providerRepository = providerRepository,
                dispatchRepository = dispatchRepository,
            ) as T
        }
    }
}
