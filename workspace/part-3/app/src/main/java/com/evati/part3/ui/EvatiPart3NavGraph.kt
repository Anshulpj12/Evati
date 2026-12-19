package com.evati.part3.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.evati.part3.EvatiPart3Application
import com.evati.part3.portal.ProviderDashboardScreen
import com.evati.part3.portal.ProviderPortalViewModel
import com.evati.part3.portal.ProviderRegistrationScreen

private object Part3Routes {
    const val DASHBOARD = "dashboard"
    const val REGISTER = "register"
}

/**
 * Navigation host connecting the Provider Portal Dashboard and Provider Registration screens.
 */
@Composable
fun EvatiPart3NavGraph(app: EvatiPart3Application) {
    val navController = rememberNavController()
    val portalViewModel: ProviderPortalViewModel = viewModel(
        factory = ProviderPortalViewModel.Factory(
            providerRepository = app.providerRepository,
            dispatchRepository = app.dispatchRepository,
        ),
    )
    val uiState by portalViewModel.uiState.collectAsState()

    NavHost(
        navController = navController,
        startDestination = Part3Routes.DASHBOARD,
    ) {
        composable(Part3Routes.DASHBOARD) {
            ProviderDashboardScreen(
                uiState = uiState,
                onOpenRegisterProvider = {
                    portalViewModel.clearMessages()
                    navController.navigate(Part3Routes.REGISTER) {
                        launchSingleTop = true
                    }
                },
                onToggleAvailability24x7 = portalViewModel::toggleAvailability24x7,
                onSimulateDemoVerification = { portalViewModel.simulateDemoVerification() },
                onUpdateAlertStatus = portalViewModel::updateAlertStatus,
                onTriggerTestSosDispatch = portalViewModel::triggerTestSosDispatch,
                onClearMessages = portalViewModel::clearMessages,
            )
        }

        composable(Part3Routes.REGISTER) {
            ProviderRegistrationScreen(
                uiState = uiState,
                onRegisterProvider = { name, type, contact, email, address, latText, lonText, services, available24x7 ->
                    portalViewModel.registerProvider(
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
                    portalViewModel.clearMessages()
                    navController.popBackStack()
                },
            )
        }
    }
}
