package com.evati.map

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.evati.contract.SafetyMapHostActions
import com.evati.model.IncidentSeverity
import com.evati.model.OfflineCacheStatus
import com.evati.model.SafetyMapUiState
import com.evati.model.SelectedMapItem
import com.evati.model.ServiceCategory
import org.maplibre.android.maps.MapView
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen 100 km Evati Safety Map powered by MapLibre Native Android and OpenFreeMap.
 *
 * Displays graded accident hotspots, pulsing 1–2 km immediate hazard circles, 10 km nearby alerts,
 * verified hospitals/ambulances/roadside shops/emergency responders, offline 100 km cache controls,
 * and tap-to-inspect detail sheets with direct emergency calling and Manual SOS escalation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafetyMapScreen(
    viewModel: SafetyMapViewModel,
    hostActions: SafetyMapHostActions? = null,
    isBackgroundServiceActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isLegendExpanded by remember { mutableStateOf(false) }

    val controller = remember(context) {
        SafetyMapController(
            context = context,
            onServiceTapped = viewModel::onServiceTapped,
            onIncidentTapped = viewModel::onIncidentTapped,
            onStyleLoadedCallback = viewModel::onStyleLoaded,
            onUserPanMap = viewModel::onUserPanMap
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onLocationPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            viewModel.onLocationPermissionResult(true)
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // Only run standalone LocationManager updates when the background monitoring service is inactive.
    DisposableEffect(uiState.hasLocationPermission, isBackgroundServiceActive, controller) {
        if (uiState.hasLocationPermission && !isBackgroundServiceActive) {
            controller.liveLocationBinder.startStandaloneLocationUpdates { update ->
                viewModel.onExternalLocationUpdate(update)
            }
        } else {
            controller.liveLocationBinder.stopStandaloneLocationUpdates()
        }
        onDispose {
            controller.liveLocationBinder.stopStandaloneLocationUpdates()
        }
    }

    val mapLifecycleGuard = remember { MapViewLifecycleGuard() }
    val mapView = remember(context) {
        MapView(context).also { view ->
            if (!mapLifecycleGuard.isCreated) {
                view.onCreate(null)
                mapLifecycleGuard.isCreated = true
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!mapLifecycleGuard.isDestroyed && !mapLifecycleGuard.isStarted) {
                        mapView.onStart()
                        mapLifecycleGuard.isStarted = true
                    }
                }

                Lifecycle.Event.ON_RESUME -> {
                    if (!mapLifecycleGuard.isDestroyed && !mapLifecycleGuard.isResumed) {
                        mapView.onResume()
                        mapLifecycleGuard.isResumed = true
                    }
                }

                Lifecycle.Event.ON_PAUSE -> {
                    if (!mapLifecycleGuard.isDestroyed && mapLifecycleGuard.isResumed) {
                        mapView.onPause()
                        mapLifecycleGuard.isResumed = false
                    }
                }

                Lifecycle.Event.ON_STOP -> {
                    if (!mapLifecycleGuard.isDestroyed && mapLifecycleGuard.isStarted) {
                        mapView.onStop()
                        mapLifecycleGuard.isStarted = false
                    }
                }

                Lifecycle.Event.ON_DESTROY -> {
                    destroyMapSafely(mapView, mapLifecycleGuard, controller)
                }

                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            destroyMapSafely(mapView, mapLifecycleGuard, controller)
        }
    }

    LaunchedEffect(uiState) {
        controller.renderState(uiState)
    }

    LaunchedEffect(viewModel, controller) {
        viewModel.cameraCommands.collect { command ->
            when (command) {
                is SafetyCameraCommand.RecenterOnDriver -> {
                    controller.recenterOnDriver(
                        lat = command.latitude,
                        lng = command.longitude,
                        zoom = command.zoom
                    )
                }

                is SafetyCameraCommand.Fit100KmOverview -> {
                    controller.fit100KmOverview(
                        lat = command.latitude,
                        lng = command.longitude
                    )
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                if (!mapLifecycleGuard.isMapAsyncRequested) {
                    mapLifecycleGuard.isMapAsyncRequested = true
                    mapView.getMapAsync { mapLibreMap ->
                        controller.attachMap(mapLibreMap, uiState)
                    }
                }
                mapView
            },
            update = { _ ->
                // MapLibre updates are pushed via LaunchedEffect(uiState) -> controller.renderState(uiState);
                // never call getMapAsync inside update.
            }
        )

        TopSafetyHud(
            uiState = uiState,
            hostActions = hostActions,
            onCategoryToggle = viewModel::selectCategoryFilter,
            onToggleHotspots = viewModel::toggleHotspots,
            onToggleRecentAlerts = viewModel::toggleRecentAlerts,
            onToggleOfflineMode = viewModel::toggleOfflinePreviewMode,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp)
        )

        BottomSafetyHud(
            uiState = uiState,
            hostActions = hostActions,
            isLegendExpanded = isLegendExpanded,
            onToggleLegend = { isLegendExpanded = !isLegendExpanded },
            onRecenter = viewModel::recenterOnDriver,
            onToggle100KmOverview = viewModel::toggle100KmOverview,
            onCache100KmOffline = viewModel::download100KmOfflineCache,
            onSimulateMove = viewModel::simulateDriverStep,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        )

        val selectedItem = uiState.selectedItem
        if (selectedItem != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = viewModel::dismissSelection,
                sheetState = sheetState
            ) {
                when (selectedItem) {
                    is SelectedMapItem.Service -> {
                        ServiceDetailSheetContent(
                            item = selectedItem,
                            onCallClick = { phoneNumber ->
                                hostActions?.onCallEmergencyProvider(phoneNumber)
                                val dialIntent = Intent(
                                    Intent.ACTION_DIAL,
                                    Uri.parse("tel:$phoneNumber")
                                )
                                runCatching { context.startActivity(dialIntent) }
                            }
                        )
                    }

                    is SelectedMapItem.Incident -> {
                        IncidentDetailSheetContent(item = selectedItem)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopSafetyHud(
    uiState: SafetyMapUiState,
    hostActions: SafetyMapHostActions?,
    onCategoryToggle: (ServiceCategory) -> Unit,
    onToggleHotspots: () -> Unit,
    onToggleRecentAlerts: () -> Unit,
    onToggleOfflineMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shadowElevation = 4.dp,
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (hostActions != null) {
                        IconButton(
                            onClick = hostActions::onBackClick,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "100 km Safety Map",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${uiState.servicePins.size} providers • ${uiState.hotspots.size} hotspots",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Nearby10KmAlertPill(alertCount = uiState.nearby10KmAlertCount)

            OfflineStatusChip(
                status = uiState.offlineStatus,
                progress = uiState.offlineDownloadProgress,
                onClick = onToggleOfflineMode
            )
        }

        AnimatedVisibility(visible = uiState.immediateHazardCount > 0) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFB71C1C),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${uiState.immediateHazardCount} Immediate Hazard (1–2 km)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        val nearestText = uiState.nearestHazardKm?.let {
                            String.format(Locale.US, "Nearest incident %.1f km ahead — drive cautiously", it)
                        } ?: "Recent accident reported within 2 km radius"
                        Text(
                            text = nearestText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.92f)
                        )
                    }
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SafetyFilterChip(
                    label = "Hospitals",
                    selected = ServiceCategory.HOSPITAL in uiState.selectedCategories,
                    icon = Icons.Rounded.LocalHospital,
                    selectedColor = Color(0xFFD32F2F),
                    onClick = { onCategoryToggle(ServiceCategory.HOSPITAL) }
                )
            }
            item {
                SafetyFilterChip(
                    label = "Ambulances",
                    selected = ServiceCategory.AMBULANCE in uiState.selectedCategories,
                    icon = Icons.Rounded.LocalShipping,
                    selectedColor = Color(0xFFE65100),
                    onClick = { onCategoryToggle(ServiceCategory.AMBULANCE) }
                )
            }
            item {
                SafetyFilterChip(
                    label = "Shops",
                    selected = ServiceCategory.SHOP in uiState.selectedCategories,
                    icon = Icons.Rounded.Build,
                    selectedColor = Color(0xFF1565C0),
                    onClick = { onCategoryToggle(ServiceCategory.SHOP) }
                )
            }
            item {
                SafetyFilterChip(
                    label = "Services",
                    selected = ServiceCategory.EMERGENCY_SERVICE in uiState.selectedCategories,
                    icon = Icons.Rounded.Shield,
                    selectedColor = Color(0xFF2E7D32),
                    onClick = { onCategoryToggle(ServiceCategory.EMERGENCY_SERVICE) }
                )
            }
            item {
                SafetyFilterChip(
                    label = "Hotspots",
                    selected = uiState.showHotspots,
                    icon = Icons.Rounded.Layers,
                    selectedColor = Color(0xFFB71C1C),
                    onClick = onToggleHotspots
                )
            }
            item {
                SafetyFilterChip(
                    label = "Alerts",
                    selected = uiState.showRecentAlerts,
                    icon = Icons.Rounded.NotificationsActive,
                    selectedColor = Color(0xFFF57F17),
                    onClick = onToggleRecentAlerts
                )
            }
        }
    }
}

@Composable
private fun Nearby10KmAlertPill(alertCount: Int) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (alertCount > 0) Color(0xFFFFF3E0) else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = if (alertCount > 0) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "$alertCount • 10 km",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (alertCount > 0) Color(0xFFBF360C) else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun OfflineStatusChip(
    status: OfflineCacheStatus,
    progress: Int,
    onClick: () -> Unit
) {
    val (label, icon, containerColor, contentColor) = when (status) {
        OfflineCacheStatus.READY -> QuadValues(
            "Offline Cached",
            Icons.Rounded.CloudDone,
            Color(0xFFE0F2F1),
            Color(0xFF00695C)
        )

        OfflineCacheStatus.OFFLINE_MODE -> QuadValues(
            "Offline Mode",
            Icons.Rounded.CloudOff,
            Color(0xFFFFEBEE),
            Color(0xFFB71C1C)
        )

        OfflineCacheStatus.DOWNLOADING -> QuadValues(
            "Caching $progress%",
            Icons.Rounded.CloudDownload,
            Color(0xFFE3F2FD),
            Color(0xFF0F4C81)
        )

        OfflineCacheStatus.ERROR -> QuadValues(
            "Cache Issue",
            Icons.Rounded.Warning,
            Color(0xFFFFF8E1),
            Color(0xFFE65100)
        )

        OfflineCacheStatus.IDLE -> QuadValues(
            "Online",
            Icons.Rounded.CloudDone,
            MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            MaterialTheme.colorScheme.onSurface
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        shadowElevation = 4.dp,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}

@Composable
private fun SafetyFilterChip(
    label: String,
    selected: Boolean,
    icon: ImageVector,
    selectedColor: Color,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = selectedColor.copy(alpha = 0.16f),
            selectedLabelColor = selectedColor,
            selectedLeadingIconColor = selectedColor,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        )
    )
}

@Composable
private fun BottomSafetyHud(
    uiState: SafetyMapUiState,
    hostActions: SafetyMapHostActions?,
    isLegendExpanded: Boolean,
    onToggleLegend: () -> Unit,
    onRecenter: () -> Unit,
    onToggle100KmOverview: () -> Unit,
    onCache100KmOffline: () -> Unit,
    onSimulateMove: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.Bottom
        ) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleLegend),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Map Legend",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = if (isLegendExpanded) {
                                Icons.Rounded.ExpandMore
                            } else {
                                Icons.Rounded.ExpandLess
                            },
                            contentDescription = "Toggle legend"
                        )
                    }

                    AnimatedVisibility(visible = isLegendExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(44.dp)
                                        .height(10.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                colors = listOf(
                                                    Color(0xFFFFCDD2),
                                                    Color(0xFFE53935),
                                                    Color(0xFF6E0000)
                                                )
                                            )
                                        )
                                )
                                Text(
                                    text = "Accident Hotspot (Light → Dark Red)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            LegendDotRow(
                                color = Color(0xFFD50000),
                                haloColor = Color(0x47E53935),
                                label = "Immediate Accident (1–2 km)"
                            )
                            LegendDotRow(
                                color = Color(0xFFFF8F00),
                                haloColor = Color.Transparent,
                                label = "Nearby Alert (≤ 10 km)"
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LegendMiniTag(color = Color(0xFFD32F2F), label = "Hospital")
                                LegendMiniTag(color = Color(0xFFE65100), label = "Ambulance")
                                LegendMiniTag(color = Color(0xFF1565C0), label = "Shop")
                                LegendMiniTag(color = Color(0xFF2E7D32), label = "Service")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hostActions != null) {
                    ExtendedFloatingActionButton(
                        onClick = hostActions::onTriggerManualSos,
                        containerColor = Color(0xFFD32F2F),
                        contentColor = Color.White,
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = "Manual SOS"
                            )
                        },
                        text = {
                            Text(
                                text = "SOS",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    )
                }

                FloatingActionButton(
                    onClick = onRecenter,
                    containerColor = if (uiState.isTrackingDriver) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    contentColor = if (uiState.isTrackingDriver) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Re-center on driver"
                    )
                }
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.offlineStatus == OfflineCacheStatus.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { (uiState.offlineDownloadProgress.coerceIn(0, 100)) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }

                uiState.offlineMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onToggle100KmOverview,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomOutMap,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (uiState.is100KmOverviewActive) "Driver View" else "100 km View",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = onCache100KmOffline,
                        enabled = uiState.offlineStatus != OfflineCacheStatus.DOWNLOADING,
                        modifier = Modifier.weight(1.15f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (uiState.offlineStatus == OfflineCacheStatus.DOWNLOADING) {
                                "${uiState.offlineDownloadProgress}%"
                            } else {
                                "Cache 100 km"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onSimulateMove,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Simulate",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDotRow(
    color: Color,
    haloColor: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(haloColor)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(1.5.dp, Color.White, CircleShape)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun LegendMiniTag(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServiceDetailSheetContent(
    item: SelectedMapItem.Service,
    onCallClick: (String) -> Unit
) {
    val pin = item.pin
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = pin.category.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            if (pin.verified) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFE0F2F1)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = "Verified",
                            tint = Color(0xFF00796B),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Verified",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF00796B)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = String.format(Locale.US, "%.1f km", item.distanceKm),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Text(
            text = pin.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        if (pin.address.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = pin.address,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (pin.servicesOffered.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                pin.servicesOffered.forEach { serviceTag ->
                    AssistChip(
                        onClick = {},
                        label = {
                            Text(
                                text = serviceTag.replace('_', ' '),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }
        }

        Button(
            onClick = { onCallClick(pin.contactNumber) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Phone,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Call ${pin.contactNumber}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun IncidentDetailSheetContent(item: SelectedMapItem.Incident) {
    val pin = item.pin
    val badgeColor = if (item.isImmediateHazard) Color(0xFFB71C1C) else Color(0xFFE65100)
    val badgeContainer = if (item.isImmediateHazard) Color(0xFFFFDAD6) else Color(0xFFFFF3E0)
    val severityColor = when (pin.severity) {
        IncidentSeverity.CRITICAL -> Color(0xFFB71C1C)
        IncidentSeverity.HIGH -> Color(0xFFD84315)
        IncidentSeverity.MODERATE -> Color(0xFFF57F17)
    }
    val formattedTime = remember(pin.reportedAtMs) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(pin.reportedAtMs))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = badgeContainer
            ) {
                Text(
                    text = if (item.isImmediateHazard) {
                        "1–2 km Immediate Hazard"
                    } else {
                        "10 km Nearby Alert"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = severityColor.copy(alpha = 0.14f)
            ) {
                Text(
                    text = pin.severity.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = severityColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = String.format(Locale.US, "%.1f km", item.distanceKm),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
        }

        Text(
            text = pin.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        if (pin.description.isNotBlank()) {
            Text(
                text = pin.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AccessTime,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Reported at $formattedTime",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun destroyMapSafely(
    mapView: MapView,
    guard: MapViewLifecycleGuard,
    controller: SafetyMapController
) {
    if (guard.isDestroyed) return
    if (guard.isResumed) {
        mapView.onPause()
        guard.isResumed = false
    }
    if (guard.isStarted) {
        mapView.onStop()
        guard.isStarted = false
    }
    controller.cleanup()
    mapView.onDestroy()
    guard.isDestroyed = true
}

private class MapViewLifecycleGuard {
    var isCreated: Boolean = false
    var isStarted: Boolean = false
    var isResumed: Boolean = false
    var isDestroyed: Boolean = false
    var isMapAsyncRequested: Boolean = false
}

private data class QuadValues<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
