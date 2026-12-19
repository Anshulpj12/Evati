package com.evati.part4

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.evati.part4.map.SafetyMapScreen
import com.evati.part4.map.SafetyMapViewModel
import com.evati.part4.ui.theme.EvatiTheme

/**
 * Standalone Activity hosting Evati Part 4's 100 km Safety Map.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as EvatiPart4Application
        setContent {
            EvatiTheme {
                val safetyMapViewModel: SafetyMapViewModel = viewModel(
                    factory = SafetyMapViewModel.Factory(
                        application = app,
                        localSafetyDataCache = app.localSafetyDataCache,
                        offlineMapCacheManager = app.offlineMapCacheManager
                    )
                )
                SafetyMapScreen(viewModel = safetyMapViewModel)
            }
        }
    }
}
