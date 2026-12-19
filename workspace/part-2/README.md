# Evati Part 2: Background GPS Monitoring, Crash Detection & Safety Timer

Standalone Android app module (`com.evati.part2`) isolated inside `workspace/part-2/`.

## Architecture

### Pure Kotlin Logic (no Android imports)
- `contract/Part1ContractsMirror.kt`: exact mirror of Part 1 models (`DriverProfile`, `Vehicle`, `VehicleType`, `JourneyOutcome`, `JourneyRecord`, `SafetyState`, `SafetyOverview`) and integration interfaces (`JourneyLifecycleListener`, `DriverAlertContextProvider`, `JourneyHistorySink`, `JourneyTelemetryBridge`).
- `contract/Part3SosPayloadContract.kt`: exact mirror of Part 3 `TriggerSource` (`AUTO_TIMER_EXPIRED`, `MANUAL_SOS`) and `EmergencyDispatchRequest` (identical field names, types, defaults, and declaration order), plus `SosDispatchListener` and `JourneyTelemetrySnapshot`.
- `detection/CrashDetectionConfig.kt`: thresholds and timers (30 s countdown, +60 s × 3 extensions, 25 m max accuracy, 2 consecutive low-speed fixes, 60 s cooldown, 120 s restart grace window).
- `detection/SpeedDropDetector.kt`: detects sudden speed drops while ignoring fixes with accuracy > 25 m, gradual slowdowns, and single noisy spikes. Enforces cooldown after confirmed detection.
- `detection/SafetyTimerManager.kt`: manages 30 s countdown, +60 s extension (max 3), auto-cancel on speed recovery or "I'm safe", restart recovery (resume before deadline, send SOS within 120 s grace, mark expired after 120 s), and at-most-one SOS per journey.
- `permissions/PermissionPolicy.kt`: SDK-aware runtime permission ordering (foreground location → background location API 29+ → `POST_NOTIFICATIONS` API 33+).

### Android Glue
- `permissions/LocationPermissionHelper.kt`: runtime permission status wrapper around `PermissionPolicy`.
- `service/SharedPrefsSafetyTimerStore.kt`: `SharedPreferences` persistence for `SafetyTimerManager`.
- `service/LocationUpdatesManager.kt`: `FusedLocationProviderClient` wrapper emitting `LocationFix`.
- `service/NotificationHelper.kt`: persistent foreground notification and urgent interactive countdown notification (`I'm Safe`, `Extend +1 min`, `SOS Now`).
- `service/SafetyTimerAlarmScheduler.kt` & `service/SafetyTimerAlarmReceiver.kt`: `AlarmManager` deadline wakeups and notification action forwarding.
- `service/JourneyMonitoringService.kt`: Foreground Service (`foregroundServiceType="location"`) implementing `JourneyTelemetryBridge` and exposing `telemetryState: StateFlow<JourneyTelemetryState>`, `driverContextProvider`, and `sosDispatchListener`.
- `ui/JourneyTelemetryState.kt`, `ui/ManualSosButtonHandler.kt`, `ui/SafetyCheckPromptActivity.kt`: Jetpack Compose safety check screen and action helpers.

## Merge Hooks

Inject during app merge:
- `JourneyMonitoringService.driverContextProvider = <Part 1 DriverAlertContextProvider>`
- `JourneyMonitoringService.sosDispatchListener = SosDispatchListener { request -> ... }` (maps directly to Part 3 `EmergencyDispatchGateway.dispatchEmergencyAlert`)
- Observe `JourneyMonitoringService.telemetryState` for live speed, coordinates, and countdown state.

Copy permissions and component entries from `AndroidManifest_permissions_snippet.xml` into the unified app manifest. Every component declares `android:exported` explicitly.

## Running Unit Tests

Requires JDK 17, Gradle 8.9 (or Gradle wrapper), and Android SDK (`compileSdk = 35`):

```bash
cd workspace/part-2
gradle wrapper --gradle-version 8.9   # if gradlew is not present
./gradlew :app:testDebugUnitTest
```

No `google-services.json`, keystores, or secrets are included.
