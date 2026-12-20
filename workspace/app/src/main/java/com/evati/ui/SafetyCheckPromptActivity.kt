package com.evati.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.evati.model.SafetyState
import com.evati.service.JourneyMonitoringService
import com.evati.ui.theme.EvatiTheme
import java.util.Locale

/**
 * Interactive full-screen Compose safety check prompt displayed during a sudden speed-drop
 * countdown so the driver can confirm safety, extend the timer, or trigger immediate SOS.
 */
class SafetyCheckPromptActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            EvatiTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val state by JourneyMonitoringService.telemetryState.collectAsState()
                    SafetyCheckScreen(
                        state = state,
                        onImSafe = {
                            ManualSosButtonHandler.markDriverSafe(this)
                            finish()
                        },
                        onExtend = { ManualSosButtonHandler.extendSafetyTimer(this) },
                        onManualSos = { ManualSosButtonHandler.triggerImmediateSos(this) },
                        onDismiss = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
private fun SafetyCheckScreen(
    state: JourneyTelemetryState,
    onImSafe: () -> Unit,
    onExtend: () -> Unit,
    onManualSos: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = when (state.safetyState) {
                SafetyState.IDLE -> "Monitoring Off"
                SafetyState.JOURNEY_ACTIVE -> "Journey Monitoring Active"
                SafetyState.TIMER_COUNTDOWN -> "Are you safe?"
                SafetyState.SOS_DISPATCHED -> "Emergency Alert Sent"
            },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = String.format(Locale.US, "Speed: %.0f km/h", state.currentSpeedKmh),
            style = MaterialTheme.typography.bodyLarge,
        )

        if (state.safetyState == SafetyState.TIMER_COUNTDOWN) {
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "${state.countdownRemainingSeconds}s",
                fontSize = 56.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFD32F2F),
            )
            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onImSafe,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("I'm Safe")
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onExtend,
                enabled = state.extensionsRemaining > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Extend +1 min (${state.extensionsRemaining} left)")
            }
        } else {
            Spacer(modifier = Modifier.height(24.dp))
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Close")
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = onManualSos,
            enabled = !state.sosTriggered,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.sosTriggered) "SOS Already Sent" else "Manual SOS")
        }

        state.lastErrorMessage?.let { error ->
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = error,
                color = Color(0xFFD32F2F),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
