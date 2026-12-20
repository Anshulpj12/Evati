package com.evati.portal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.evati.alerts.GeoHashHelper
import com.evati.contract.EmergencyDispatchOutcome
import com.evati.model.AccidentHotspot
import com.evati.model.AlertStatus
import com.evati.model.DispatchLogEntry
import com.evati.model.EmergencyAlert
import com.evati.model.EmergencyProvider
import com.evati.model.HotspotRiskLevel
import com.evati.model.TriggerSource
import com.evati.model.VerificationStatus

private const val DEMO_SOS_LAT = 12.9562
private const val DEMO_SOS_LON = 77.6490

/**
 * Material 3 Hospital & Emergency Service Provider Portal Dashboard displaying provider
 * verification status, 24x7 availability, simulated SOS dispatch testing, incoming emergency
 * alerts, recent dispatch audit logs, and aggregated accident hotspots.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProviderDashboardScreen(
    uiState: ProviderPortalUiState,
    onOpenRegisterProvider: () -> Unit,
    onToggleAvailability24x7: () -> Unit,
    onSimulateDemoVerification: () -> Unit,
    onUpdateAlertStatus: (alertId: String, status: AlertStatus) -> Unit,
    onTriggerTestSosDispatch: (lat: Double, lon: Double, triggerSource: TriggerSource) -> Unit,
    onClearMessages: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
) {
    var selectedTriggerSource by remember { mutableStateOf(TriggerSource.AUTO_TIMER_EXPIRED) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Evati Provider Portal", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (uiState.isFirebaseConfigured) {
                                "Cloud Firestore + FCM Active"
                            } else {
                                "Offline Preview Demo Mode"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenRegisterProvider) {
                        Icon(
                            imageVector = Icons.Default.AddBusiness,
                            contentDescription = "Register Provider",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (uiState.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (uiState.errorMessage != null) {
                StatusBannerCard(
                    message = uiState.errorMessage,
                    isError = true,
                    onDismiss = onClearMessages,
                )
            } else if (uiState.statusMessage != null) {
                StatusBannerCard(
                    message = uiState.statusMessage,
                    isError = false,
                    onDismiss = onClearMessages,
                )
            }

            ProviderStatusCard(
                provider = uiState.currentProvider,
                isFirebaseConfigured = uiState.isFirebaseConfigured,
                onToggleAvailability24x7 = onToggleAvailability24x7,
                onSimulateDemoVerification = onSimulateDemoVerification,
                onOpenRegisterProvider = onOpenRegisterProvider,
            )

            TestSosDispatchCard(
                selectedTriggerSource = selectedTriggerSource,
                onSelectTriggerSource = { selectedTriggerSource = it },
                lastOutcome = uiState.lastDispatchOutcome,
                isLoading = uiState.isLoading,
                onTriggerDispatch = {
                    onTriggerTestSosDispatch(DEMO_SOS_LAT, DEMO_SOS_LON, selectedTriggerSource)
                },
            )

            // Incoming Emergency Alerts
            SectionHeader(
                title = "Incoming Emergency Alerts (${uiState.incomingAlerts.size})",
                subtitle = "Driver GPS, ICE phone, blood group & vehicle telemetry",
            )
            if (uiState.incomingAlerts.isEmpty()) {
                EmptySectionCard(
                    text = "No active emergency alerts. Use 'Test Automated SOS Dispatch' above to simulate a crash alert.",
                )
            } else {
                uiState.incomingAlerts.forEach { alert ->
                    IncomingAlertCard(
                        alert = alert,
                        currentProvider = uiState.currentProvider,
                        onUpdateStatus = { status -> onUpdateAlertStatus(alert.alertId, status) },
                    )
                }
            }

            // Recent Dispatch Logs
            SectionHeader(
                title = "Recent Dispatch Logs (${uiState.dispatchLogs.size})",
                subtitle = "Hospital assignment & ~10 km proximity broadcast audit trail",
            )
            if (uiState.dispatchLogs.isEmpty()) {
                EmptySectionCard(text = "No dispatch log entries recorded yet.")
            } else {
                uiState.dispatchLogs.take(6).forEach { log ->
                    DispatchLogCard(log = log)
                }
            }

            // Hotspots Summary
            SectionHeader(
                title = "Accident Hotspots Summary (${uiState.hotspots.size})",
                subtitle = "Precision-6 geohash cells ranked by incident density",
            )
            if (uiState.hotspots.isEmpty()) {
                EmptySectionCard(text = "No aggregated accident hotspots reported yet.")
            } else {
                uiState.hotspots.take(6).forEach { hotspot ->
                    HotspotSummaryCard(hotspot = hotspot)
                }
            }

            // Verified Provider Directory count summary
            val verifiedCount = uiState.providersDirectory.count {
                it.verificationStatusEnum() == VerificationStatus.VERIFIED
            }
            Text(
                text = "Directory: ${uiState.providersDirectory.size} registered provider(s), $verifiedCount verified for live SOS routing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StatusBannerCard(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                color = if (isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderStatusCard(
    provider: EmergencyProvider?,
    isFirebaseConfigured: Boolean,
    onToggleAvailability24x7: () -> Unit,
    onSimulateDemoVerification: () -> Unit,
    onOpenRegisterProvider: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (provider == null) {
                Text(
                    text = "No Provider Profile Active",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Register your hospital, ambulance service, or roadside responder unit to receive live Evati alerts.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = onOpenRegisterProvider) {
                    Text("Register Provider")
                }
                return@Column
            }

            val verification = provider.verificationStatusEnum()
            val badgeContainerColor = when (verification) {
                VerificationStatus.VERIFIED -> MaterialTheme.colorScheme.secondaryContainer
                VerificationStatus.PENDING -> MaterialTheme.colorScheme.primaryContainer
                VerificationStatus.REJECTED,
                VerificationStatus.SUSPENDED,
                -> MaterialTheme.colorScheme.tertiaryContainer
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocalHospital,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = provider.providerTypeEnum().displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                AssistChip(
                    onClick = {},
                    label = { Text(verification.displayName) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = badgeContainerColor,
                    ),
                )
            }

            Text(
                text = provider.address,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = "Contact: ${provider.contactNumber} • Geohash: ${provider.geohash}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (provider.availableServices.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    provider.availableServices.forEach { service ->
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    text = service,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "24x7 Dispatch Available",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (provider.isAvailable24x7) "Accepting emergencies" else "Currently off-duty",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = provider.isAvailable24x7,
                    onCheckedChange = { onToggleAvailability24x7() },
                )
            }

            if (!isFirebaseConfigured && verification == VerificationStatus.PENDING) {
                OutlinedButton(
                    onClick = onSimulateDemoVerification,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Verify Provider (Demo)")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestSosDispatchCard(
    selectedTriggerSource: TriggerSource,
    onSelectTriggerSource: (TriggerSource) -> Unit,
    lastOutcome: EmergencyDispatchOutcome?,
    isLoading: Boolean,
    onTriggerDispatch: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
                Column {
                    Text(
                        text = "Test Automated SOS Dispatch",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Simulates crash telemetry -> nearest verified hospital + nearby ~10 km user alert broadcast.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TriggerSource.entries.forEach { source ->
                    FilterChip(
                        selected = selectedTriggerSource == source,
                        onClick = { onSelectTriggerSource(source) },
                        label = { Text(source.displayName) },
                    )
                }
            }

            Button(
                onClick = onTriggerDispatch,
                enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Dispatch Simulated SOS Alert")
            }

            if (lastOutcome != null) {
                HorizontalDivider()
                val hospitalName = lastOutcome.nearestHospital?.name ?: "No verified hospital in 100 km"
                val distanceLabel = lastOutcome.nearestHospitalDistanceKm?.let {
                    String.format("%.2f km", it)
                } ?: "N/A"
                Text(
                    text = "Last Dispatch Result (${if (lastOutcome.dispatchedViaCloud) "Cloud" else "Demo"})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Assigned Hospital: $hospitalName ($distanceLabel)",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Nearby Users Notified: ${lastOutcome.nearbyNotifiedUserCount} • Alert ID: ${lastOutcome.alert.alertId}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IncomingAlertCard(
    alert: EmergencyAlert,
    currentProvider: EmergencyProvider?,
    onUpdateStatus: (AlertStatus) -> Unit,
) {
    val computedDistanceKm = if (alert.assignedHospitalDistanceKm > 0.0) {
        alert.assignedHospitalDistanceKm
    } else if (currentProvider != null) {
        GeoHashHelper.haversineDistanceKm(
            currentProvider.latitude,
            currentProvider.longitude,
            alert.latitude,
            alert.longitude,
        )
    } else {
        null
    }
    val status = alert.statusEnum()

    Card(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = alert.driverName.ifBlank { "Evati Driver" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                AssistChip(
                    onClick = {},
                    label = { Text(status.displayName) },
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Phone,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = alert.driverPhone.ifBlank { "N/A" },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    text = "Blood Group: ${alert.bloodGroup.ifBlank { "Unknown" }}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsCar,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "${alert.vehicleModel.ifBlank { "Vehicle" }} • ${alert.vehiclePlate.ifBlank { "No Plate" }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            val distanceText = computedDistanceKm?.let { String.format("%.2f km away", it) } ?: "Distance N/A"
            Text(
                text = "Trigger: ${alert.triggerSourceEnum().displayName} • $distanceText • Speed: ${alert.speedBeforeDropKmh.toInt()} -> ${alert.speedAfterDropKmh.toInt()} km/h",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(
                    onClick = { onUpdateStatus(AlertStatus.ACKNOWLEDGED) },
                    enabled = status != AlertStatus.ACKNOWLEDGED && status != AlertStatus.RESOLVED,
                ) {
                    Text("Acknowledge")
                }
                OutlinedButton(
                    onClick = { onUpdateStatus(AlertStatus.EN_ROUTE) },
                    enabled = status != AlertStatus.EN_ROUTE && status != AlertStatus.RESOLVED,
                ) {
                    Text("En Route")
                }
                Button(
                    onClick = { onUpdateStatus(AlertStatus.RESOLVED) },
                    enabled = status != AlertStatus.RESOLVED,
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Resolve")
                }
            }
        }
    }
}

@Composable
private fun DispatchLogCard(log: DispatchLogEntry) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = log.eventType,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (log.distanceKm > 0.0) {
                    Text(
                        text = String.format("%.2f km", log.distanceKm),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            if (log.details.isNotBlank()) {
                Text(
                    text = log.details,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                text = "Alert: ${log.alertId} • Users notified: ${log.notifiedUserCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HotspotSummaryCard(hotspot: AccidentHotspot) {
    val risk = hotspot.riskLevelEnum()
    val riskColor = when (risk) {
        HotspotRiskLevel.CRITICAL,
        HotspotRiskLevel.HIGH,
        -> MaterialTheme.colorScheme.tertiary
        HotspotRiskLevel.MODERATE -> MaterialTheme.colorScheme.primary
        HotspotRiskLevel.LOW -> MaterialTheme.colorScheme.secondary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Cell ${hotspot.geohash} (${String.format("%.4f, %.4f", hotspot.centerLatitude, hotspot.centerLongitude)})",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Incidents: ${hotspot.incidentCount} • Risk Score: ${hotspot.riskScore}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = risk.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = riskColor,
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptySectionCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(14.dp),
        )
    }
}
