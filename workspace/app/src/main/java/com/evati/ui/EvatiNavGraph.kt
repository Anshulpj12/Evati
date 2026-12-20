package com.evati.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.evati.EvatiApplication
import com.evati.auth.AuthViewModel
import com.evati.auth.LoginScreen
import com.evati.auth.RegisterScreen
import com.evati.contract.SafetyMapHostActions
import com.evati.dashboard.DashboardViewModel
import com.evati.dashboard.HomeDashboardScreen
import com.evati.dashboard.ProfileVehicleScreen
import com.evati.history.JourneyHistoryScreen
import com.evati.history.JourneyHistoryViewModel
import com.evati.map.SafetyMapScreen
import com.evati.map.SafetyMapViewModel
import com.evati.model.SafetyState
import com.evati.permissions.LocationPermissionHelper
import com.evati.permissions.PermissionPolicy
import com.evati.portal.ProviderDashboardScreen
import com.evati.portal.ProviderPortalViewModel
import com.evati.portal.ProviderRegistrationScreen
import com.evati.service.JourneyMonitoringService
import java.util.Locale

private object EvatiRoutes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val HOME = "home"
    const val PROFILE_VEHICLE = "profile_vehicle"
    const val JOURNEY_HISTORY = "journey_history"
    const val SAFETY_MAP = "safety_map"
    const val PROVIDER_PORTAL = "provider_portal"
    const val PROVIDER_REGISTER = "provider_register"
}

/**
 * Unified Compose navigation host connecting Authentication, Driver Dashboard & Profile,
 * Journey History, 100 km Safety Map, Emergency Provider Portal, and the foreground
 * crash safety-check countdown overlay.
 */
@Composable
fun EvatiNavGraph(app: EvatiApplication) {
    val context = LocalContext.current
    val navController = rememberNavController()

    val authViewModel: AuthViewModel = viewModel(
        factory = AuthViewModel.Factory(app.authRepository),
    )
    val dashboardViewModel: DashboardViewModel = viewModel(
        factory = DashboardViewModel.Factory(
            driverRepository = app.driverRepository,
            journeyRepository = app.journeyRepository,
            lifecycleListener = app.journeyLifecycleListener,
            telemetrySnapshots = JourneyMonitoringService.telemetrySnapshot,
            onTriggerManualSos = { ManualSosButtonHandler.triggerImmediateSos(context) },
        ),
    )
    val historyViewModel: JourneyHistoryViewModel = viewModel(
        factory = JourneyHistoryViewModel.Factory(app.journeyRepository),
    )
    val safetyMapViewModel: SafetyMapViewModel = viewModel(
        factory = SafetyMapViewModel.Factory(
            application = app,
            localSafetyDataCache = app.localSafetyDataCache,
            offlineMapCacheManager = app.offlineMapCacheManager,
            liveDriverLocationFeed = app.liveDriverLocationAdapter,
            safetyMapDataFeed = app.safetyMapDataFeed,
        ),
    )
    val providerPortalViewModel: ProviderPortalViewModel = viewModel(
        factory = ProviderPortalViewModel.Factory(
            providerRepository = app.providerRepository,
            dispatchRepository = app.dispatchRepository,
        ),
    )

    val session by authViewModel.session.collectAsState()
    val authUiState by authViewModel.uiState.collectAsState()
    val dashboardUiState by dashboardViewModel.uiState.collectAsState()
    val historyUiState by historyViewModel.uiState.collectAsState()
    val portalUiState by providerPortalViewModel.uiState.collectAsState()
    val telemetryState by JourneyMonitoringService.telemetryState.collectAsState()

    var pendingJourneyActivation by remember { mutableStateOf(false) }
    var promptedBackgroundLocation by remember { mutableStateOf(false) }
    var promptedNotifications by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val decision = LocationPermissionHelper.nextDecision(context)
        if (!decision.canMonitorInForeground) {
            pendingJourneyActivation = false
            Toast.makeText(
                context,
                decision.warningMessage ?: "Location permission is required for Journey Mode.",
                Toast.LENGTH_LONG,
            ).show()
            return@rememberLauncherForActivityResult
        }

        if (pendingJourneyActivation) {
            when {
                decision.step == PermissionPolicy.Step.REQUEST_BACKGROUND_LOCATION && !promptedBackgroundLocation -> {
                    promptedBackgroundLocation = true
                    return@rememberLauncherForActivityResult
                }

                decision.step == PermissionPolicy.Step.REQUEST_NOTIFICATIONS && !promptedNotifications -> {
                    promptedNotifications = true
                    return@rememberLauncherForActivityResult
                }

                else -> {
                    pendingJourneyActivation = false
                    decision.warningMessage?.let { warning ->
                        Toast.makeText(context, warning, Toast.LENGTH_SHORT).show()
                    }
                    dashboardViewModel.toggleJourneyMode()
                }
            }
        }
    }

    // Trigger follow-up runtime permission step cleanly when background or notifications still need one prompt.
    LaunchedEffect(pendingJourneyActivation, promptedBackgroundLocation, promptedNotifications) {
        if (!pendingJourneyActivation) return@LaunchedEffect
        val decision = LocationPermissionHelper.nextDecision(context)
        if (!decision.canMonitorInForeground) return@LaunchedEffect

        if (decision.step == PermissionPolicy.Step.REQUEST_BACKGROUND_LOCATION && promptedBackgroundLocation) {
            permissionLauncher.launch(decision.permissionsToRequest.toTypedArray())
        } else if (decision.step == PermissionPolicy.Step.REQUEST_NOTIFICATIONS && promptedNotifications) {
            permissionLauncher.launch(decision.permissionsToRequest.toTypedArray())
        }
    }

    LaunchedEffect(session) {
        dashboardViewModel.bindSession(session)
        val activeSession = session
        if (activeSession != null) {
            historyViewModel.bindDriver(activeSession.uid, activeSession.isPreviewDemo)
            navController.navigate(EvatiRoutes.HOME) {
                popUpTo(EvatiRoutes.LOGIN) { inclusive = true }
                launchSingleTop = true
            }
        } else {
            historyViewModel.unbind()
            navController.navigate(EvatiRoutes.LOGIN) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = EvatiRoutes.LOGIN,
        ) {
            composable(EvatiRoutes.LOGIN) {
                LoginScreen(
                    uiState = authUiState,
                    isFirebaseConfigured = authViewModel.isFirebaseConfigured,
                    onSignIn = authViewModel::signIn,
                    onForgotPassword = authViewModel::sendPasswordReset,
                    onNavigateToRegister = {
                        authViewModel.clearMessages()
                        navController.navigate(EvatiRoutes.REGISTER)
                    },
                    onEnterDemoMode = authViewModel::enterPreviewDemoMode,
                )
            }

            composable(EvatiRoutes.REGISTER) {
                RegisterScreen(
                    uiState = authUiState,
                    onRegister = authViewModel::register,
                    onNavigateToLogin = {
                        authViewModel.clearMessages()
                        navController.popBackStack()
                    },
                )
            }

            composable(EvatiRoutes.HOME) {
                HomeDashboardScreen(
                    uiState = dashboardUiState,
                    onToggleJourneyMode = {
                        val isIdle = dashboardUiState.safetyOverview.safetyState == SafetyState.IDLE
                        if (!isIdle) {
                            dashboardViewModel.toggleJourneyMode()
                        } else {
                            val decision = LocationPermissionHelper.nextDecision(context)
                            when {
                                !decision.canMonitorInForeground -> {
                                    pendingJourneyActivation = true
                                    permissionLauncher.launch(decision.permissionsToRequest.toTypedArray())
                                }

                                decision.step == PermissionPolicy.Step.REQUEST_BACKGROUND_LOCATION &&
                                    !promptedBackgroundLocation -> {
                                    promptedBackgroundLocation = true
                                    pendingJourneyActivation = true
                                    permissionLauncher.launch(decision.permissionsToRequest.toTypedArray())
                                }

                                decision.step == PermissionPolicy.Step.REQUEST_NOTIFICATIONS &&
                                    !promptedNotifications -> {
                                    promptedNotifications = true
                                    pendingJourneyActivation = true
                                    permissionLauncher.launch(decision.permissionsToRequest.toTypedArray())
                                }

                                else -> {
                                    decision.warningMessage?.let { warning ->
                                        Toast.makeText(context, warning, Toast.LENGTH_SHORT).show()
                                    }
                                    dashboardViewModel.toggleJourneyMode()
                                }
                            }
                        }
                    },
                    onOpenProfileVehicle = {
                        dashboardViewModel.clearBanner()
                        navController.navigate(EvatiRoutes.PROFILE_VEHICLE)
                    },
                    onOpenJourneyHistory = {
                        navController.navigate(EvatiRoutes.JOURNEY_HISTORY)
                    },
                    onOpenSafetyMap = {
                        navController.navigate(EvatiRoutes.SAFETY_MAP)
                    },
                    onOpenProviderPortal = {
                        navController.navigate(EvatiRoutes.PROVIDER_PORTAL)
                    },
                    onTriggerManualSos = dashboardViewModel::triggerManualSos,
                    onSignOut = {
                        historyViewModel.unbind()
                        authViewModel.signOut()
                    },
                )
            }

            composable(EvatiRoutes.PROFILE_VEHICLE) {
                ProfileVehicleScreen(
                    uiState = dashboardUiState,
                    onSaveProfile = dashboardViewModel::updateProfile,
                    onAddVehicle = dashboardViewModel::addOrUpdateVehicle,
                    onSelectActiveVehicle = dashboardViewModel::selectActiveVehicle,
                    onBack = {
                        dashboardViewModel.clearBanner()
                        navController.popBackStack()
                    },
                )
            }

            composable(EvatiRoutes.JOURNEY_HISTORY) {
                JourneyHistoryScreen(
                    uiState = historyUiState,
                    onRefresh = {
                        session?.uid?.let { uid -> historyViewModel.refreshFromCloud(uid) }
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(EvatiRoutes.SAFETY_MAP) {
                val mapHostActions = remember(navController, context) {
                    object : SafetyMapHostActions {
                        override fun onBackClick() {
                            navController.popBackStack()
                        }

                        override fun onCallEmergencyProvider(contactNumber: String) {
                            // Handled by SafetyMapScreen dial intent.
                        }

                        override fun onTriggerManualSos() {
                            ManualSosButtonHandler.triggerImmediateSos(context)
                            Toast.makeText(
                                context,
                                "Manual SOS triggered — dispatching emergency alert.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                SafetyMapScreen(
                    viewModel = safetyMapViewModel,
                    hostActions = mapHostActions,
                    isBackgroundServiceActive = telemetryState.isServiceRunning,
                )
            }

            composable(EvatiRoutes.PROVIDER_PORTAL) {
                ProviderDashboardScreen(
                    uiState = portalUiState,
                    onOpenRegisterProvider = {
                        providerPortalViewModel.clearMessages()
                        navController.navigate(EvatiRoutes.PROVIDER_REGISTER) {
                            launchSingleTop = true
                        }
                    },
                    onToggleAvailability24x7 = providerPortalViewModel::toggleAvailability24x7,
                    onSimulateDemoVerification = {
                        providerPortalViewModel.simulateDemoVerification()
                    },
                    onUpdateAlertStatus = providerPortalViewModel::updateAlertStatus,
                    onTriggerTestSosDispatch = providerPortalViewModel::triggerTestSosDispatch,
                    onClearMessages = providerPortalViewModel::clearMessages,
                    onNavigateBack = {
                        providerPortalViewModel.clearMessages()
                        navController.popBackStack()
                    },
                )
            }

            composable(EvatiRoutes.PROVIDER_REGISTER) {
                ProviderRegistrationScreen(
                    uiState = portalUiState,
                    onRegisterProvider = { name, type, contact, email, address, latText, lonText, services, available24x7 ->
                        providerPortalViewModel.registerProvider(
                            name = name,
                            providerType = type,
                            contactNumber = contact,
                            email = email,
                            address = address,
                            latitudeText = latText,
                            longitudeText = lonText,
                            availableServices = services,
                            isAvailable24x7 = available24x7,
                            onRegistered = {
                                navController.popBackStack()
                            },
                        )
                    },
                    onNavigateBack = {
                        providerPortalViewModel.clearMessages()
                        navController.popBackStack()
                    },
                )
            }
        }

        if (telemetryState.safetyState == SafetyState.TIMER_COUNTDOWN) {
            SafetyCheckCountdownOverlay(
                telemetry = telemetryState,
                onImSafe = { ManualSosButtonHandler.markDriverSafe(context) },
                onExtend = { ManualSosButtonHandler.extendSafetyTimer(context) },
                onSosNow = { ManualSosButtonHandler.triggerImmediateSos(context) },
            )
        }
    }
}

/**
 * Full-screen foreground safety check countdown overlay displayed whenever
 * [JourneyMonitoringService.telemetryState] enters [SafetyState.TIMER_COUNTDOWN].
 */
@Composable
private fun SafetyCheckCountdownOverlay(
    telemetry: JourneyTelemetryState,
    onImSafe: () -> Unit,
    onExtend: () -> Unit,
    onSosNow: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = Color(0xFFD32F2F),
                    modifier = Modifier.size(44.dp),
                )

                Text(
                    text = "Sudden Speed Drop Detected",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = String.format(
                        Locale.US,
                        "Are you safe? Auto-SOS dispatches when timer reaches 0s (Speed: %.0f km/h).",
                        telemetry.currentSpeedKmh,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = "${telemetry.countdownRemainingSeconds}s",
                    fontSize = 52.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFD32F2F),
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onImSafe,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text("I'm Safe", fontWeight = FontWeight.Bold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onExtend,
                        enabled = telemetry.extensionsRemaining > 0,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Text("+1 Min (${telemetry.extensionsRemaining})")
                    }

                    Button(
                        onClick = onSosNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFD32F2F),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Text("SOS Now", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
