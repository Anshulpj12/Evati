# Evati — Unified Merge Plan (`com.evati`)

> Consolidates `workspace/part-1`, `workspace/part-2`, `workspace/part-3`, and `workspace/part-4` into a single production Android Studio project under `workspace/` (`applicationId = "com.evati"`, `namespace = "com.evati"`) and Firebase backend under `workspace/firebase/`.
>
> **Strict Rule**: `workspace/part-1/`, `workspace/part-2/`, `workspace/part-3/`, and `workspace/part-4/` MUST remain completely untouched.

---

## 1. Unified Project Structure (`workspace/`)

```text
workspace/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew
├── gradlew.bat
├── README.md
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
│       ├── gradle-wrapper.jar
│       └── gradle-wrapper.properties
├── firebase/
│   ├── firebase.json
│   ├── firestore.rules
│   ├── firestore.indexes.json
│   ├── SCHEMA.md
│   └── functions/
│       ├── package.json
│       ├── index.js
│       ├── dispatchService.js
│       ├── geospatial.js
│       └── test/
│           └── geospatial.test.js
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/
        │   │   ├── drawable/
        │   │   │   ├── ic_evati_emergency.xml
        │   │   │   ├── ic_marker_ambulance.xml
        │   │   │   ├── ic_marker_emergency_service.xml
        │   │   │   ├── ic_marker_hospital.xml
        │   │   │   ├── ic_marker_nearby_alert.xml
        │   │   │   ├── ic_marker_recent_accident.xml
        │   │   │   └── ic_marker_shop.xml
        │   │   └── values/
        │   │       ├── colors.xml
        │   │       ├── strings.xml
        │   │       └── themes.xml
        │   └── java/com/evati/
        │       ├── EvatiApplication.kt
        │       ├── MainActivity.kt
        │       ├── model/                  (Unified Part 1 + Part 3 + Part 4 domain models)
        │       ├── contract/               (EvatiIntegrationContracts.kt — single canonical contracts)
        │       ├── auth/                   (Part 1 Auth)
        │       ├── dashboard/              (Part 1 Driver Profile, Vehicle & Home Dashboard)
        │       ├── history/                (Part 1 Room DB + Hybrid Journey History)
        │       ├── detection/              (Part 2 Crash Detection & Safety Timer state machine)
        │       ├── permissions/            (Part 2 Runtime Permission Policy & Helper)
        │       ├── service/                (Part 2 Foreground Monitoring Service, Alarms & Notifications)
        │       ├── alerts/                 (Part 3 FCM, GeoHash & Emergency Dispatch Repository)
        │       ├── portal/                 (Part 3 Hospital & Emergency Provider Portal)
        │       ├── layers/                 (Part 4 GeoJSON & MapLibre Layer Builders)
        │       ├── offline/                (Part 4 Room Safety Cache & MapLibre OfflineManager)
        │       ├── map/                    (Part 4 Safety Map + Part 2/3 Bridges)
        │       └── ui/
        │           ├── theme/EvatiTheme.kt
        │           ├── EvatiNavGraph.kt
        │           ├── JourneyTelemetryState.kt
        │           ├── ManualSosButtonHandler.kt
        │           └── SafetyCheckPromptActivity.kt
        └── test/java/com/evati/
            ├── auth/AuthValidatorTest.kt
            ├── contract/ContractParityTest.kt
            ├── detection/SafetyTimerManagerTest.kt
            ├── detection/SpeedDropDetectorTest.kt
            ├── history/JourneyMetricsCalculatorTest.kt
            ├── permissions/PermissionPolicyTest.kt
            ├── alerts/EmergencyDispatchCalculatorTest.kt
            ├── alerts/GeoHashHelperTest.kt
            ├── layers/RadiusFilterTest.kt
            └── layers/SafetyGeoJsonBuilderTest.kt
```

---

## 2. Build, Gradle & Manifest Unification

### 2.1 Gradle & Version Catalog (`workspace/gradle/libs.versions.toml`)
- Copy `gradlew`, `gradlew.bat`, and `gradle/wrapper/*` from `workspace/part-2/`.
- `workspace/settings.gradle.kts`: `rootProject.name = "Evati"`, `include(":app")`, `google()`, `mavenCentral()`, `gradlePluginPortal()`.
- Unified versions:
  - `agp = "8.7.3"`
  - `kotlin = "2.0.21"` (**fix**: `kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }`)
  - `ksp = "2.0.21-1.0.27"`
  - `coreKtx = "1.15.0"`
  - `lifecycleRuntimeKtx = "2.8.7"` (includes `androidx-lifecycle-runtime-compose` and `androidx-lifecycle-viewmodel-compose`)
  - `activityCompose = "1.9.3"`
  - `composeBom = "2024.12.01"`
  - `navigationCompose = "2.8.5"`
  - `room = "2.6.1"` (`room-runtime`, `room-ktx`, `ksp(room-compiler)`)
  - `firebaseBom = "33.7.0"` (`firebase-auth`, `firebase-firestore`, `firebase-messaging`, `firebase-functions`)
  - `googleServices = "4.4.2"`
  - `playServicesLocation = "21.3.0"`
  - `maplibreSdk = "11.8.0"`
  - `coroutines = "1.9.0"` (`kotlinx-coroutines-android`, `kotlinx-coroutines-play-services`)
  - `junit = "4.13.2"`, `androidxJunit = "1.2.1"`, `espressoCore = "3.6.1"`
- `workspace/app/build.gradle.kts`:
  - `namespace = "com.evati"`, `applicationId = "com.evati"`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`.
  - Conditional `google-services`: `if (file("google-services.json").exists()) { apply(plugin = "com.google.gms.google-services") }`.
  - `testOptions { unitTests.isReturnDefaultValues = true }`.
  - Java 17 / `jvmTarget = "17"`, `compose = true`.

### 2.2 Merged `AndroidManifest.xml`
- 11 deduplicated permissions:
  `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`, `USE_FULL_SCREEN_INTENT`, `WAKE_LOCK`, `SCHEDULE_EXACT_ALARM`.
- `<application>`:
  - `android:name=".EvatiApplication"`
  - `android:allowBackup="false"`
  - `android:label="@string/app_name"` (`"Evati"`)
  - `android:supportsRtl="true"`
  - `android:theme="@style/Theme.Evati"`
- FCM `<meta-data>`:
  - `com.google.firebase.messaging.default_notification_icon` -> `@drawable/ic_evati_emergency`
  - `com.google.firebase.messaging.default_notification_channel_id` -> `evati_hospital_emergency`
- Components:
  - `MainActivity` (`exported="true"`, `LAUNCHER`, `Theme.Evati`)
  - `SafetyCheckPromptActivity` (`.ui.SafetyCheckPromptActivity`, `exported="false"`, `launchMode="singleTop"`, `showWhenLocked="true"`, `turnScreenOn="true"`, `Theme.Evati`)
  - `JourneyMonitoringService` (`.service.JourneyMonitoringService`, `exported="false"`, `foregroundServiceType="location"`)
  - `SafetyTimerAlarmReceiver` (`.service.SafetyTimerAlarmReceiver`, `exported="false"`)
  - `EvatiFirebaseMessagingService` (`.alerts.EvatiFirebaseMessagingService`, `exported="false"`, `com.google.firebase.MESSAGING_EVENT`)

---

## 3. Canonical Models & Contracts (`com.evati.model` & `com.evati.contract`)

All mirrors (`Part1ContractsMirror.kt`, `Part3SosPayloadContract.kt`) are eliminated. Every module imports the single canonical types below.

### 3.1 `com.evati.model`
- `DriverProfile.kt`: `DriverProfile`
- `Vehicle.kt`: `VehicleType`, `Vehicle`
- `JourneyRecord.kt`: `JourneyOutcome`, `JourneyRecord`
- `SafetyStatus.kt`: `SafetyState`, `SafetyOverview`
- `EmergencyAlert.kt`: `AlertStatus`, `TriggerSource`, `EmergencyAlert`, `DispatchLogEntry`
- `EmergencyProvider.kt`: `ProviderType`, `VerificationStatus`, `EmergencyProvider`
- `AccidentHotspot.kt`: `HotspotRiskLevel`, `AccidentHotspot`
- `MapServicePin.kt`: `ServiceCategory`, `MapServicePin`
- `HotspotPoint.kt`: `HotspotPoint`
- `RecentIncidentPin.kt`: `IncidentSeverity`, `RecentIncidentPin`
- `SafetyMapUiState.kt`: `OfflineCacheStatus`, `CachedRegionSummary`, `SelectedMapItem`, `SafetyMapUiState`

### 3.2 `com.evati.contract.EvatiIntegrationContracts.kt`
Locked exact signatures shared across M2, M3, and M4:

```kotlin
package com.evati.contract

import com.evati.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface JourneyLifecycleListener {
    fun onJourneyModeActivated(journeyId: String, driverUid: String, vehicleId: String)
    fun onJourneyModeStopped(journeyId: String)
}

interface DriverAlertContextProvider {
    fun getActiveDriverProfile(): DriverProfile?
    fun getActiveVehicle(): Vehicle?
}

interface JourneyHistorySink {
    suspend fun saveCompletedJourney(record: JourneyRecord)
}

data class JourneyTelemetrySnapshot(
    val journeyId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val bearingDegrees: Float = 0f,
    val speedKmh: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val timestampMs: Long = 0L,
    val safetyState: SafetyState = SafetyState.IDLE,
    val isBackgroundServiceRunning: Boolean = false,
)

interface JourneyTelemetryBridge {
    val currentSpeedKmh: StateFlow<Double>
    val isBackgroundServiceRunning: StateFlow<Boolean>
    val telemetrySnapshot: StateFlow<JourneyTelemetrySnapshot>
}

data class EmergencyDispatchRequest(
    val driverUid: String,
    val driverName: String,
    val driverPhone: String,
    val emergencyContactPhone: String = "",
    val bloodGroup: String = "",
    val vehicleId: String = "",
    val vehicleModel: String = "",
    val vehiclePlate: String = "",
    val vehicleType: String = "",
    val vehicleColor: String = "",
    val triggerSource: TriggerSource = TriggerSource.MANUAL_SOS,
    val speedBeforeDropKmh: Double = 0.0,
    val speedAfterDropKmh: Double = 0.0,
    val latitude: Double,
    val longitude: Double,
)

data class EmergencyDispatchOutcome(
    val alert: EmergencyAlert,
    val nearestHospital: EmergencyProvider?,
    val nearestHospitalDistanceKm: Double?,
    val nearbyNotifiedUserCount: Int,
    val dispatchedViaCloud: Boolean,
)

fun interface SosDispatchListener {
    suspend fun onSosTriggered(request: EmergencyDispatchRequest): Result<Unit>
}

fun buildEmergencyDispatchRequest(
    driver: DriverProfile?,
    vehicle: Vehicle?,
    triggerSource: TriggerSource,
    speedBeforeDropKmh: Double,
    speedAfterDropKmh: Double,
    latitude: Double,
    longitude: Double,
    fallbackDriverUid: String = "",
): EmergencyDispatchRequest

interface EmergencyDispatchGateway {
    suspend fun dispatchEmergencyAlert(request: EmergencyDispatchRequest): Result<EmergencyDispatchOutcome>
    fun observeActiveAlertsNear(latitude: Double, longitude: Double, radiusKm: Double = 2.0): Flow<List<EmergencyAlert>>
    fun observeHotspotsNear(latitude: Double, longitude: Double, radiusKm: Double = 100.0): Flow<List<AccidentHotspot>>
    fun observeVerifiedProvidersNear(latitude: Double, longitude: Double, radiusKm: Double = 100.0): Flow<List<EmergencyProvider>>
}

interface ProviderDirectoryGateway {
    suspend fun getVerifiedProvidersInRadius(latitude: Double, longitude: Double, radiusKm: Double = 100.0): Result<List<EmergencyProvider>>
}

interface UserLocationSyncGateway {
    suspend fun updateLiveUserLocation(
        uid: String,
        latitude: Double,
        longitude: Double,
        isJourneyActive: Boolean,
        acceptsProximityAlerts: Boolean = true,
        fcmToken: String = "",
    ): Result<Unit>
}

object SafetyMapConstants {
    const val OPENFREEMAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    const val RECENT_ACCIDENT_HIGHLIGHT_KM = 2.0
    const val NEARBY_EMERGENCY_ALERT_KM = 10.0
    const val SAFETY_MAP_COVERAGE_KM = 100.0
}

data class SafetyLocationUpdate(
    val latitude: Double,
    val longitude: Double,
    val bearingDegrees: Float = 0f,
    val speedKmh: Double = 0.0,
    val accuracyMeters: Float = 10f,
    val timestampMs: Long = System.currentTimeMillis(),
)

interface LiveDriverLocationFeed {
    val locationUpdates: StateFlow<SafetyLocationUpdate?>
}

interface SafetyMapDataFeed {
    val verifiedProviders: StateFlow<List<MapServicePin>>
    val hotspots: StateFlow<List<HotspotPoint>>
    val recentIncidents: StateFlow<List<RecentIncidentPin>>
}

interface SafetyMapHostActions {
    fun onBackClick() = Unit
    fun onCallEmergencyProvider(contactNumber: String) = Unit
    fun onTriggerManualSos() = Unit
}
```

---

## 4. Critical Integration Fixes & Wiring

1. **`EvatiApplication` (`com.evati.EvatiApplication`)**:
   - `onCreate()` calls `MapLibre.getInstance(this)` **FIRST**, then `EvatiNotificationChannels.ensureChannels(this)`.
   - Initializes:
     - `authRepository: AuthRepository` (`FirebaseAuthRepository`)
     - `driverRepository: DriverRepository` (`FirebaseDriverRepository`)
     - `journeyRepository: JourneyRepository` (`HybridJourneyRepository` backed by `EvatiLocalDatabase`)
     - `dispatchRepository: EmergencyDispatchRepository` (`FirebaseEmergencyDispatchRepository`)
     - `providerRepository: ProviderVerificationRepository` (`FirebaseProviderVerificationRepository`)
     - `cacheDatabase: SafetyCacheDatabase`, `localSafetyDataCache: LocalSafetyDataCache`, `offlineMapCacheManager: OfflineMapCacheManager`
     - `liveDriverLocationAdapter: LiveDriverLocationAdapter`
     - `safetyMapDataFeed: FirestoreSafetyMapDataFeed`
     - `journeyLifecycleListener: JourneyLifecycleListener` (`ServiceJourneyLifecycleListener(this)`)
   - Binds service hooks:
     - `JourneyMonitoringService.driverContextProvider = driverRepository`
     - `JourneyMonitoringService.sosDispatchListener = SosDispatchListener { req -> dispatchRepository.dispatchEmergencyAlert(req).map { } }`
     - `JourneyMonitoringService.journeyHistorySink = journeyRepository`
     - `JourneyMonitoringService.userLocationSyncGateway = dispatchRepository`

2. **`JourneyMonitoringService` (`com.evati.service.JourneyMonitoringService`)**:
   - Persists `activeDriverUid`, driver/vehicle snapshot (`driverName`, `driverPhone`, `emergencyContactPhone`, `bloodGroup`, `vehicleId`, `vehicleModel`, `vehiclePlate`, `vehicleType`, `vehicleColor`), and trip accumulator state (`journeyStartedAtMs`, `startLat`, `startLng`, `totalDistanceKm`, `maxSpeedKmh`, `speedSumKmh`, `speedSampleCount`) in `SharedPreferences` (`SharedPrefsSafetyTimerStore` / trip store) so `START_STICKY` process death recovers full driver/SOS/trip context.
   - On null-intent `START_STICKY` restart: restores `activeJourneyId` and `activeDriverUid`; if persisted timer status is `TimerStatus.IDLE` (no active journey), calls `stopJourneyMonitoring(); stopSelf(); return START_NOT_STICKY`.
   - Resets `sosTriggered = false`, `lastSosTriggerSource = null`, `extensionsUsed = 0`, `lastErrorMessage = null`, and trip accumulators on `ACTION_START_JOURNEY` and `stopJourneyMonitoring()`.
   - `LocationUpdatesManager`: drops fixes where `!location.hasSpeed()` instead of fabricating `0.0` speed; propagates `bearingDegrees`.
   - Computes real Haversine trip `distanceKm`, `startLat`, `startLng`, `endLat`, `endLng`, `avgSpeedKmh`, `maxSpeedKmh`, and `status` (`JourneyOutcome.SOS_TRIGGERED` if `sosTriggered` else `JourneyOutcome.COMPLETED`) and saves via `journeyHistorySink?.saveCompletedJourney(record)` on an IO `CoroutineScope(SupervisorJob() + Dispatchers.IO)` (so `onDestroy()` cancelling `serviceScope` never aborts saving!).
   - Guards `ACTION_MANUAL_SOS` from `IDLE`: fetches a single/last-known location fix via `LocationUpdatesManager.getSingleOrLastLocation(...)` when no live fix is cached, dispatches SOS using persisted/provider context, and cleanly stops foreground service if not in an active journey.
   - Throttles `UserLocationSyncGateway.updateLiveUserLocation(...)` (>= 10 s or >= 50 m displacement) during active journeys, and sends `isJourneyActive = false` on stop.
   - Emits both `telemetryState: StateFlow<JourneyTelemetryState>` and `telemetrySnapshot: StateFlow<JourneyTelemetrySnapshot>` (implements `JourneyTelemetryBridge`).

3. **`DashboardViewModel` & `HomeDashboardScreen` (`com.evati.dashboard`)**:
   - `DashboardViewModel(driverRepository, journeyRepository, lifecycleListener, telemetrySnapshots, onTriggerManualSos)` observes `telemetrySnapshots` (`JourneyMonitoringService.telemetrySnapshot`) in real time.
   - Disables End Journey button during `SafetyState.TIMER_COUNTDOWN` and routes/warns cleanly if tapped.
   - Exposes `triggerManualSos()` and wires `HomeDashboardScreen` with:
     - Live speed display (`"%.0f km/h".format(safety.currentSpeedKmh)`)
     - `"Manual SOS"` button when journey is active (and SOS not yet sent)
     - `"Open 100 km Safety Map"` button
     - `"Open Provider Portal"` button
   - `FirebaseDriverRepository`: uses `SetOptions.merge()` instead of `update()` for `activeVehicleId` on `drivers/{uid}` in both `saveVehicle` and `setActiveVehicle`.

4. **`JourneyHistoryViewModel` (`com.evati.history`)**:
   - Cancels previous `observeJob` and `syncJob` in `bindDriver(...)` on account switch and exposes `unbind()` called on sign out.

5. **`NotificationHelper` & `SafetyCheckPromptActivity` (`com.evati.service`, `com.evati.ui`)**:
   - `NotificationHelper.buildMonitoringNotification` opens `com.evati.MainActivity` (via `Intent().setClassName(context, "com.evati.MainActivity")`).
   - `SafetyCheckPromptActivity` uses `EvatiTheme`, removes duplicate standalone Start/Stop buttons, and calls `ManualSosButtonHandler.markDriverSafe(this); finish()` on `"I'm Safe"`.

6. **`PermissionPolicy` & `LocationPermissionHelper` (`com.evati.permissions`)**:
   - `PermissionPolicy.evaluate` checks `!status.foregroundLocationGranted` (accepts fine OR coarse without infinite re-prompt).
   - Warns cleanly rather than hard-locking if `ACCESS_BACKGROUND_LOCATION` is denied.

7. **`FirestoreSafetyMapDataFeed` & `LiveDriverLocationAdapter` (`com.evati.map`)**:
   - `FirestoreSafetyMapDataFeed(dispatchGateway: EmergencyDispatchGateway, locationFeed: LiveDriverLocationFeed)` bridges Part 3 -> Part 4 `SafetyMapDataFeed`.
   - Maps `ProviderType.REPAIR_SHOP` -> `ServiceCategory.SHOP`.
   - Calls `observeActiveAlertsNear(..., radiusKm = SafetyMapConstants.SAFETY_MAP_COVERAGE_KM)` (100.0 km) and reads `approxLatitude`/`approxLongitude` (no victim PII).
   - Quantizes / thresholds center updates by `>= 5.0 km` before `flatMapLatest` re-subscribes Firestore streams so listeners do not thrash.
   - `LiveDriverLocationAdapter(telemetryFlow: StateFlow<JourneyTelemetrySnapshot>)` implements `LiveDriverLocationFeed`.

8. **`SafetyMapScreen`, `ProviderDashboardScreen`, `EvatiNavGraph` (`com.evati.map`, `com.evati.portal`, `com.evati.ui`)**:
   - `SafetyMapScreen` takes `isBackgroundServiceActive: Boolean = false` (or reads telemetry) and gates `startStandaloneLocationUpdates` so it runs ONLY when Part 2's service is NOT active. Supports `hostActions` (`onBackClick`, `onCallEmergencyProvider`, `onTriggerManualSos`) including a Manual SOS action button when `hostActions != null`.
   - `ProviderDashboardScreen` adds `onNavigateBack: (() -> Unit)? = null` in `TopAppBar`.
   - `EvatiNavGraph` wires `LOGIN`, `REGISTER`, `HOME`, `PROFILE_VEHICLE`, `JOURNEY_HISTORY`, `SAFETY_MAP`, `PROVIDER_PORTAL`, `PROVIDER_REGISTER` plus foreground `SafetyCheckCountdownOverlay` whenever `telemetryState.safetyState == SafetyState.TIMER_COUNTDOWN`.

9. **Firebase Migration (`workspace/firebase/`)**:
   - Migrates `workspace/part-3/firebase/` into `workspace/firebase/`.
   - Adds `workspace/firebase/firebase.json`.
   - Preserves and verifies `(driverUid ASC, startedAtEpochMs DESC)` composite index on `journeys` in `firestore.indexes.json`.

---

## 5. Strictly Disjoint 4-Worker Execution Spec

All paths below are relative to `c:\Users\anshul prajapati\OneDrive\Desktop\Evati\workspace\`. Zero files overlap between M1, M2, M3, and M4. `workspace/part-1..4/` are read-only sources.

### Merge Worker M1 — Gradle, Wrapper, Manifest, Resources & Firebase
**Owned files (exclusive):**
- `workspace/settings.gradle.kts`
- `workspace/build.gradle.kts`
- `workspace/gradle.properties`
- `workspace/gradle/libs.versions.toml`
- `workspace/gradlew`
- `workspace/gradlew.bat`
- `workspace/gradle/wrapper/gradle-wrapper.jar`
- `workspace/gradle/wrapper/gradle-wrapper.properties`
- `workspace/app/build.gradle.kts`
- `workspace/app/proguard-rules.pro`
- `workspace/app/src/main/AndroidManifest.xml`
- `workspace/app/src/main/res/values/strings.xml`
- `workspace/app/src/main/res/values/colors.xml`
- `workspace/app/src/main/res/values/themes.xml`
- `workspace/app/src/main/res/drawable/ic_evati_emergency.xml`
- `workspace/app/src/main/res/drawable/ic_marker_ambulance.xml`
- `workspace/app/src/main/res/drawable/ic_marker_emergency_service.xml`
- `workspace/app/src/main/res/drawable/ic_marker_hospital.xml`
- `workspace/app/src/main/res/drawable/ic_marker_nearby_alert.xml`
- `workspace/app/src/main/res/drawable/ic_marker_recent_accident.xml`
- `workspace/app/src/main/res/drawable/ic_marker_shop.xml`
- `workspace/firebase/firebase.json`
- `workspace/firebase/firestore.rules`
- `workspace/firebase/firestore.indexes.json`
- `workspace/firebase/SCHEMA.md`
- `workspace/firebase/functions/package.json`
- `workspace/firebase/functions/index.js`
- `workspace/firebase/functions/dispatchService.js`
- `workspace/firebase/functions/geospatial.js`
- `workspace/firebase/functions/test/geospatial.test.js`

### Merge Worker M2 — Unified Models, Contracts, Auth, Dashboard & History
**Owned files (exclusive):**
- `workspace/app/src/main/java/com/evati/model/DriverProfile.kt`
- `workspace/app/src/main/java/com/evati/model/Vehicle.kt`
- `workspace/app/src/main/java/com/evati/model/JourneyRecord.kt`
- `workspace/app/src/main/java/com/evati/model/SafetyStatus.kt`
- `workspace/app/src/main/java/com/evati/model/EmergencyAlert.kt`
- `workspace/app/src/main/java/com/evati/model/EmergencyProvider.kt`
- `workspace/app/src/main/java/com/evati/model/AccidentHotspot.kt`
- `workspace/app/src/main/java/com/evati/model/MapServicePin.kt`
- `workspace/app/src/main/java/com/evati/model/HotspotPoint.kt`
- `workspace/app/src/main/java/com/evati/model/RecentIncidentPin.kt`
- `workspace/app/src/main/java/com/evati/model/SafetyMapUiState.kt`
- `workspace/app/src/main/java/com/evati/contract/EvatiIntegrationContracts.kt`
- `workspace/app/src/main/java/com/evati/auth/AuthRepository.kt`
- `workspace/app/src/main/java/com/evati/auth/AuthValidator.kt`
- `workspace/app/src/main/java/com/evati/auth/AuthViewModel.kt`
- `workspace/app/src/main/java/com/evati/auth/LoginScreen.kt`
- `workspace/app/src/main/java/com/evati/auth/RegisterScreen.kt`
- `workspace/app/src/main/java/com/evati/dashboard/DriverRepository.kt`
- `workspace/app/src/main/java/com/evati/dashboard/DashboardViewModel.kt`
- `workspace/app/src/main/java/com/evati/dashboard/HomeDashboardScreen.kt`
- `workspace/app/src/main/java/com/evati/dashboard/ProfileVehicleScreen.kt`
- `workspace/app/src/main/java/com/evati/history/EvatiLocalDatabase.kt`
- `workspace/app/src/main/java/com/evati/history/JourneyDao.kt`
- `workspace/app/src/main/java/com/evati/history/JourneyEntity.kt`
- `workspace/app/src/main/java/com/evati/history/JourneyHistoryScreen.kt`
- `workspace/app/src/main/java/com/evati/history/JourneyHistoryViewModel.kt`
- `workspace/app/src/main/java/com/evati/history/JourneyRepository.kt`
- `workspace/app/src/test/java/com/evati/auth/AuthValidatorTest.kt`
- `workspace/app/src/test/java/com/evati/history/JourneyMetricsCalculatorTest.kt`

### Merge Worker M3 — Background GPS, Crash Detection, Safety Timer & Permissions
**Owned files (exclusive):**
- `workspace/app/src/main/java/com/evati/detection/CrashDetectionConfig.kt`
- `workspace/app/src/main/java/com/evati/detection/SafetyTimerManager.kt`
- `workspace/app/src/main/java/com/evati/detection/SpeedDropDetector.kt`
- `workspace/app/src/main/java/com/evati/permissions/LocationPermissionHelper.kt`
- `workspace/app/src/main/java/com/evati/permissions/PermissionPolicy.kt`
- `workspace/app/src/main/java/com/evati/service/JourneyMonitoringService.kt`
- `workspace/app/src/main/java/com/evati/service/LocationUpdatesManager.kt`
- `workspace/app/src/main/java/com/evati/service/NotificationHelper.kt`
- `workspace/app/src/main/java/com/evati/service/SafetyTimerAlarmReceiver.kt`
- `workspace/app/src/main/java/com/evati/service/SafetyTimerAlarmScheduler.kt`
- `workspace/app/src/main/java/com/evati/service/ServiceJourneyLifecycleListener.kt`
- `workspace/app/src/main/java/com/evati/service/SharedPrefsSafetyTimerStore.kt`
- `workspace/app/src/main/java/com/evati/ui/JourneyTelemetryState.kt`
- `workspace/app/src/main/java/com/evati/ui/ManualSosButtonHandler.kt`
- `workspace/app/src/main/java/com/evati/ui/SafetyCheckPromptActivity.kt`
- `workspace/app/src/test/java/com/evati/contract/ContractParityTest.kt`
- `workspace/app/src/test/java/com/evati/detection/SafetyTimerManagerTest.kt`
- `workspace/app/src/test/java/com/evati/detection/SpeedDropDetectorTest.kt`
- `workspace/app/src/test/java/com/evati/permissions/PermissionPolicyTest.kt`

### Merge Worker M4 — Alerts, Provider Portal, 100 km Map, Offline Cache & Unified App Shell
**Owned files (exclusive):**
- `workspace/app/src/main/java/com/evati/alerts/EmergencyDispatchRepository.kt`
- `workspace/app/src/main/java/com/evati/alerts/EvatiFirebaseMessagingService.kt`
- `workspace/app/src/main/java/com/evati/alerts/GeoHashHelper.kt`
- `workspace/app/src/main/java/com/evati/alerts/NotificationPayloadParser.kt`
- `workspace/app/src/main/java/com/evati/portal/ProviderDashboardScreen.kt`
- `workspace/app/src/main/java/com/evati/portal/ProviderPortalViewModel.kt`
- `workspace/app/src/main/java/com/evati/portal/ProviderRegistrationScreen.kt`
- `workspace/app/src/main/java/com/evati/portal/ProviderVerificationRepository.kt`
- `workspace/app/src/main/java/com/evati/layers/HotspotHeatmapLayer.kt`
- `workspace/app/src/main/java/com/evati/layers/RecentAccidentLayer.kt`
- `workspace/app/src/main/java/com/evati/layers/SafetyGeoJsonBuilder.kt`
- `workspace/app/src/main/java/com/evati/layers/ServiceMarkersLayer.kt`
- `workspace/app/src/main/java/com/evati/offline/LocalSafetyDataCache.kt`
- `workspace/app/src/main/java/com/evati/offline/OfflineMapCacheManager.kt`
- `workspace/app/src/main/java/com/evati/offline/SafetyCacheDao.kt`
- `workspace/app/src/main/java/com/evati/offline/SafetyCacheDatabase.kt`
- `workspace/app/src/main/java/com/evati/map/FirestoreSafetyMapDataFeed.kt`
- `workspace/app/src/main/java/com/evati/map/LiveDriverLocationAdapter.kt`
- `workspace/app/src/main/java/com/evati/map/LiveLocationBinder.kt`
- `workspace/app/src/main/java/com/evati/map/SafetyMapController.kt`
- `workspace/app/src/main/java/com/evati/map/SafetyMapScreen.kt`
- `workspace/app/src/main/java/com/evati/map/SafetyMapViewModel.kt`
- `workspace/app/src/main/java/com/evati/ui/theme/EvatiTheme.kt`
- `workspace/app/src/main/java/com/evati/ui/EvatiNavGraph.kt`
- `workspace/app/src/main/java/com/evati/EvatiApplication.kt`
- `workspace/app/src/main/java/com/evati/MainActivity.kt`
- `workspace/README.md`
- `workspace/app/src/test/java/com/evati/alerts/EmergencyDispatchCalculatorTest.kt`
- `workspace/app/src/test/java/com/evati/alerts/GeoHashHelperTest.kt`
- `workspace/app/src/test/java/com/evati/layers/RadiusFilterTest.kt`
- `workspace/app/src/test/java/com/evati/layers/SafetyGeoJsonBuilderTest.kt`

---

## 6. Verification & Acceptance Criteria

1. **Zero edits to `workspace/part-1..4/`**: all 4 source directories remain unchanged.
2. **Gradle compilation & unit tests**:
   - `./gradlew :app:testDebugUnitTest :app:assembleDebug` (or `gradlew.bat`) passes with 0 errors and 100% test pass rate across all 10 unit test suites.
   - `node --test workspace/firebase/functions/test/geospatial.test.js` passes.
3. **Contract & package integrity**:
   - Zero `com.evati.part1`, `com.evati.part2`, `com.evati.part3`, or `com.evati.part4` package/import references anywhere under `workspace/app/`.
   - Single canonical `EmergencyDispatchRequest`, `TriggerSource`, `DriverProfile`, `Vehicle`, `JourneyRecord`, `SafetyState`, `SafetyOverview`.
4. **Critical runtime behavior checks**:
   - `EvatiApplication` calls `MapLibre.getInstance(this)` first, creates channels, initializes repos, and binds all 4 `JourneyMonitoringService` hooks (`driverContextProvider`, `sosDispatchListener`, `journeyHistorySink`, `userLocationSyncGateway`).
   - `JourneyMonitoringService` persists driver/vehicle/trip context across `START_STICKY` restarts, stops if `IDLE` on null restart, drops `!location.hasSpeed()`, computes real trip metrics & saves `JourneyRecord` (`SOS_TRIGGERED` vs `COMPLETED`), guards Manual SOS from `IDLE`, and throttles live location sync.
   - `FirestoreSafetyMapDataFeed` maps `REPAIR_SHOP -> SHOP`, streams `observeActiveAlertsNear(..., 100.0)` with obfuscated coordinates, and throttles center changes (~5 km) via `flatMapLatest`.
   - `SafetyMapScreen` gates standalone GPS updates when Part 2's service is active; `SafetyCheckPromptActivity` uses `EvatiTheme` and finishes on `"I'm Safe"`; `EvatiNavGraph` shows foreground countdown overlay on `SafetyState.TIMER_COUNTDOWN`.
