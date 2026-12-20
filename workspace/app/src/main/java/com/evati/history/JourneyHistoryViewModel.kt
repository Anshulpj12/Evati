package com.evati.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.evati.model.JourneyRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JourneyHistoryUiState(
    val journeys: List<JourneyRecord> = emptyList(),
    val summary: JourneyHistorySummary = JourneyHistorySummary(),
    val isSyncing: Boolean = false,
    val syncError: String? = null,
)

class JourneyHistoryViewModel(
    private val journeyRepository: JourneyRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(JourneyHistoryUiState())
    val uiState: StateFlow<JourneyHistoryUiState> = _uiState.asStateFlow()

    private var observedDriverUid: String? = null
    private var observeJob: Job? = null
    private var syncJob: Job? = null

    fun bindDriver(driverUid: String, isPreviewDemo: Boolean) {
        if (observedDriverUid == driverUid && observeJob?.isActive == true) return
        observedDriverUid = driverUid
        observeJob?.cancel()
        syncJob?.cancel()

        observeJob = viewModelScope.launch {
            if (isPreviewDemo) {
                journeyRepository.seedDemoHistoryIfEmpty(
                    driverUid = driverUid,
                    vehicleId = "demo-vehicle-01",
                    vehicleLabel = "Hyundai i20 • TN-09-AB-1234",
                )
            }
            journeyRepository.observeJourneyHistory(driverUid).collectLatest { records ->
                _uiState.update {
                    it.copy(
                        journeys = records,
                        summary = JourneyMetricsCalculator.summarize(records),
                    )
                }
            }
        }

        if (!isPreviewDemo) {
            refreshFromCloud(driverUid)
        }
    }

    fun refreshFromCloud(driverUid: String) {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, syncError = null) }
            val result = journeyRepository.syncFromCloud(driverUid)
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    syncError = result.exceptionOrNull()?.localizedMessage,
                )
            }
        }
    }

    /**
     * Cancels active observation and cloud sync jobs and resets UI state on driver sign-out.
     */
    fun unbind() {
        observeJob?.cancel()
        syncJob?.cancel()
        observeJob = null
        syncJob = null
        observedDriverUid = null
        _uiState.value = JourneyHistoryUiState()
    }

    class Factory(private val journeyRepository: JourneyRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            JourneyHistoryViewModel(journeyRepository) as T
    }
}
