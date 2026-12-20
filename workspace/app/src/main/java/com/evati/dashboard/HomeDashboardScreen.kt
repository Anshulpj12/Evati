package com.evati.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.evati.model.SafetyState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDashboardScreen(
    uiState: DashboardUiState,
    onToggleJourneyMode: () -> Unit,
    onOpenProfileVehicle: () -> Unit,
    onOpenJourneyHistory: () -> Unit,
    onOpenSafetyMap: () -> Unit = {},
    onOpenProviderPortal: () -> Unit = {},
    onTriggerManualSos: () -> Unit = {},
    onSignOut: () -> Unit,
) {
    val profile = uiState.profile
    val activeVehicle = uiState.activeVehicle
    val safety = uiState.safetyOverview
    val isJourneyActive = safety.safetyState != SafetyState.IDLE
    val isTimerCountdown = safety.safetyState == SafetyState.TIMER_COUNTDOWN
    val formattedSpeed = String.format(Locale.US, "%.0f km/h", safety.currentSpeedKmh)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Evati Home", fontWeight = FontWeight.Bold)
                        if (uiState.session?.isPreviewDemo == true) {
                            Text(
                                text = "Offline Preview Mode",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenProfileVehicle) {
                        Icon(Icons.Default.Person, contentDescription = "Profile & Vehicles")
                    }
                    IconButton(onClick = onSignOut) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out")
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
            if (uiState.statusMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = uiState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Journey & Safety Status Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isJourneyActive) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "  Journey & Safety Status",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        AssistChip(
                            onClick = {},
                            label = { Text(if (isJourneyActive) "ACTIVE" else "IDLE") },
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = safety.safetyState.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = safety.safetyState.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "  Live Speed: $formattedSpeed",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "GPS: ${if (safety.gpsReady) "Ready" else "Waiting"}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Emergency Contact: ${if (profile?.emergencyContactPhone.isNullOrBlank()) "Not Set" else "Configured"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onToggleJourneyMode,
                        enabled = !isTimerCountdown,
                        colors = if (isJourneyActive) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                    ) {
                        Icon(
                            imageVector = if (isJourneyActive) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                        )
                        Text(
                            text = when {
                                isTimerCountdown -> "  Safety Check Active — Respond First"
                                isJourneyActive -> "  End Journey & Save Trip"
                                else -> "  Activate Journey Mode"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    if (isJourneyActive && safety.safetyState != SafetyState.SOS_DISPATCHED) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onTriggerManualSos,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                            )
                            Text(
                                text = "  Manual SOS — Trigger Emergency Alert",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // Driver Profile Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Driver Profile",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        TextButton(onClick = onOpenProfileVehicle) {
                            Text("Edit")
                        }
                    }
                    Text(
                        text = profile?.fullName?.ifBlank { "Driver Name Not Set" } ?: "Loading...",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Phone: ${profile?.phoneNumber?.ifBlank { "Not set" } ?: "-"}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Email: ${profile?.email?.ifBlank { "-" } ?: "-"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!profile?.emergencyContactPhone.isNullOrBlank()) {
                        Text(
                            text = "Emergency Contact: ${profile?.emergencyContactName} (${profile?.emergencyContactPhone})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            // Active Vehicle Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.DirectionsCar, contentDescription = null)
                            Text(
                                text = "  Active Vehicle",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        TextButton(onClick = onOpenProfileVehicle) {
                            Text("Manage")
                        }
                    }
                    if (activeVehicle != null) {
                        Text(
                            text = "${activeVehicle.model} (${activeVehicle.vehicleType.displayName})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Plate: ${activeVehicle.plateNumber} • Color: ${activeVehicle.color.ifBlank { "N/A" }}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text(
                            text = "No vehicle registered yet. Add your vehicle details for emergency alerts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Navigation Actions
            Button(
                onClick = onOpenSafetyMap,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Default.Map, contentDescription = null)
                Text("  Open 100 km Safety Map")
            }

            OutlinedButton(
                onClick = onOpenJourneyHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Default.History, contentDescription = null)
                Text("  View Journey History")
            }

            OutlinedButton(
                onClick = onOpenProviderPortal,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Default.LocalHospital, contentDescription = null)
                Text("  Hospital & Service Provider Portal")
            }
        }
    }
}
