package com.evati.part1.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.evati.part1.EvatiApplication
import com.evati.part1.auth.AuthViewModel
import com.evati.part1.auth.LoginScreen
import com.evati.part1.auth.RegisterScreen
import com.evati.part1.dashboard.DashboardViewModel
import com.evati.part1.dashboard.HomeDashboardScreen
import com.evati.part1.dashboard.ProfileVehicleScreen
import com.evati.part1.history.JourneyHistoryScreen
import com.evati.part1.history.JourneyHistoryViewModel

private object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val HOME = "home"
    const val PROFILE_VEHICLE = "profile_vehicle"
    const val JOURNEY_HISTORY = "journey_history"
}

@Composable
fun EvatiNavGraph(app: EvatiApplication) {
    val navController = rememberNavController()

    val authViewModel: AuthViewModel = viewModel(
        factory = AuthViewModel.Factory(app.authRepository),
    )
    val dashboardViewModel: DashboardViewModel = viewModel(
        factory = DashboardViewModel.Factory(app.driverRepository, app.journeyRepository),
    )
    val historyViewModel: JourneyHistoryViewModel = viewModel(
        factory = JourneyHistoryViewModel.Factory(app.journeyRepository),
    )

    val session by authViewModel.session.collectAsState()
    val authUiState by authViewModel.uiState.collectAsState()
    val dashboardUiState by dashboardViewModel.uiState.collectAsState()
    val historyUiState by historyViewModel.uiState.collectAsState()

    LaunchedEffect(session) {
        dashboardViewModel.bindSession(session)
        val activeSession = session
        if (activeSession != null) {
            historyViewModel.bindDriver(activeSession.uid, activeSession.isPreviewDemo)
            navController.navigate(Routes.HOME) {
                popUpTo(Routes.LOGIN) { inclusive = true }
                launchSingleTop = true
            }
        } else {
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.LOGIN,
    ) {
        composable(Routes.LOGIN) {
            LoginScreen(
                uiState = authUiState,
                isFirebaseConfigured = authViewModel.isFirebaseConfigured,
                onSignIn = authViewModel::signIn,
                onForgotPassword = authViewModel::sendPasswordReset,
                onNavigateToRegister = {
                    authViewModel.clearMessages()
                    navController.navigate(Routes.REGISTER)
                },
                onEnterDemoMode = authViewModel::enterPreviewDemoMode,
            )
        }

        composable(Routes.REGISTER) {
            RegisterScreen(
                uiState = authUiState,
                onRegister = authViewModel::register,
                onNavigateToLogin = {
                    authViewModel.clearMessages()
                    navController.popBackStack()
                },
            )
        }

        composable(Routes.HOME) {
            HomeDashboardScreen(
                uiState = dashboardUiState,
                onToggleJourneyMode = dashboardViewModel::toggleJourneyMode,
                onOpenProfileVehicle = {
                    dashboardViewModel.clearBanner()
                    navController.navigate(Routes.PROFILE_VEHICLE)
                },
                onOpenJourneyHistory = {
                    navController.navigate(Routes.JOURNEY_HISTORY)
                },
                onSignOut = authViewModel::signOut,
            )
        }

        composable(Routes.PROFILE_VEHICLE) {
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

        composable(Routes.JOURNEY_HISTORY) {
            JourneyHistoryScreen(
                uiState = historyUiState,
                onRefresh = {
                    session?.uid?.let { uid -> historyViewModel.refreshFromCloud(uid) }
                },
                onBack = { navController.popBackStack() },
            )
        }
    }
}
