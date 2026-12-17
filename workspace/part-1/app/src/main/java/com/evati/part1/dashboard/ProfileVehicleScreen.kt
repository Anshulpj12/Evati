package com.evati.part1.dashboard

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import com.evati.part1.model.VehicleType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileVehicleScreen(
    uiState: DashboardUiState,
    onSaveProfile: (
        fullName: String,
        phone: String,
        emergencyName: String,
        emergencyPhone: String,
        bloodGroup: String,
        licenseNumber: String,
    ) -> Unit,
    onAddVehicle: (
        model: String,
        plateNumber: String,
        type: VehicleType,
        color: String,
        makeActive: Boolean,
    ) -> Unit,
    onSelectActiveVehicle: (String) -> Unit,
    onBack: () -> Unit,
) {
    val profile = uiState.profile

    var fullName by remember(profile?.uid) { mutableStateOf(profile?.fullName.orEmpty()) }
    var phone by remember(profile?.uid) { mutableStateOf(profile?.phoneNumber.orEmpty()) }
    var emergencyName by remember(profile?.uid) { mutableStateOf(profile?.emergencyContactName.orEmpty()) }
    var emergencyPhone by remember(profile?.uid) { mutableStateOf(profile?.emergencyContactPhone.orEmpty()) }
    var bloodGroup by remember(profile?.uid) { mutableStateOf(profile?.bloodGroup.orEmpty()) }
    var licenseNumber by remember(profile?.uid) { mutableStateOf(profile?.licenseNumber.orEmpty()) }

    var vehicleModel by remember { mutableStateOf("") }
    var plateNumber by remember { mutableStateOf("") }
    var vehicleColor by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(VehicleType.CAR) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile & Vehicles") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.statusMessage != null) {
                Text(
                    text = uiState.statusMessage,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (uiState.errorMessage != null) {
                Text(
                    text = uiState.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Text(
                text = "Driver Details",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text("Full Name") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Registered Mobile Number") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = emergencyName,
                onValueChange = { emergencyName = it },
                label = { Text("Emergency Contact Name") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = emergencyPhone,
                onValueChange = { emergencyPhone = it },
                label = { Text("Emergency Contact Phone") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = bloodGroup,
                    onValueChange = { bloodGroup = it },
                    label = { Text("Blood Group") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = licenseNumber,
                    onValueChange = { licenseNumber = it },
                    label = { Text("License No.") },
                    modifier = Modifier.weight(2f),
                )
            }

            Button(
                onClick = {
                    onSaveProfile(
                        fullName,
                        phone,
                        emergencyName,
                        emergencyPhone,
                        bloodGroup,
                        licenseNumber,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save Driver Profile")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                text = "Registered Vehicles",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            uiState.vehicles.forEach { vehicle ->
                val isSelected = vehicle.vehicleId == uiState.activeVehicle?.vehicleId
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "${vehicle.model} (${vehicle.vehicleType.displayName})",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${vehicle.plateNumber} • ${vehicle.color.ifBlank { "N/A" }}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Active Vehicle",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            OutlinedButton(onClick = { onSelectActiveVehicle(vehicle.vehicleId) }) {
                                Text("Set Active")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Add New Vehicle",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            OutlinedTextField(
                value = vehicleModel,
                onValueChange = { vehicleModel = it },
                label = { Text("Vehicle Model (e.g., Honda City)") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = plateNumber,
                    onValueChange = { plateNumber = it },
                    label = { Text("Plate Number") },
                    modifier = Modifier.weight(1.4f),
                )
                OutlinedTextField(
                    value = vehicleColor,
                    onValueChange = { vehicleColor = it },
                    label = { Text("Color") },
                    modifier = Modifier.weight(1f),
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VehicleType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = { Text(type.name) },
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    onAddVehicle(vehicleModel, plateNumber, selectedType, vehicleColor, true)
                    vehicleModel = ""
                    plateNumber = ""
                    vehicleColor = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Add & Set Active Vehicle")
            }
        }
    }
}
