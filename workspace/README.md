# Evati — Unified Driver Safety, Crash Detection & Emergency Dispatch (`com.evati`)

Evati is a unified Android + Firebase emergency safety platform combining driver authentication and journey history, continuous background GPS crash detection with a 30-second safety-check countdown, automated nearest-hospital & 10 km proximity SOS dispatch, and an offline-capable 100 km MapLibre Safety Map.

---

## Architecture Overview

### Android App (`workspace/app`, `applicationId = "com.evati"`)

| Package | Responsibility |
| :--- | :--- |
| `com.evati.model` | Canonical domain models (`DriverProfile`, `Vehicle`, `JourneyRecord`, `SafetyState`, `EmergencyAlert`, `EmergencyProvider`, `AccidentHotspot`, `MapServicePin`, `HotspotPoint`, `RecentIncidentPin`, `SafetyMapUiState`). |
| `com.evati.contract` | Unified cross-module contracts (`JourneyLifecycleListener`, `DriverAlertContextProvider`, `JourneyHistorySink`, `JourneyTelemetryBridge`, `EmergencyDispatchGateway`, `ProviderDirectoryGateway`, `UserLocationSyncGateway`, `LiveDriverLocationFeed`, `SafetyMapDataFeed`, `SafetyMapHostActions`). |
| `com.evati.auth` | Firebase Email/Password authentication, validation, and Offline Preview Demo Mode (`FirebaseAuthRepository`, `AuthViewModel`, `LoginScreen`, `RegisterScreen`). |
| `com.evati.dashboard` | Driver profile, vehicle garage, and Journey Mode dashboard (`FirebaseDriverRepository`, `DashboardViewModel`, `HomeDashboardScreen`, `ProfileVehicleScreen`). |
| `com.evati.history` | Offline-first Room + Firestore Journey History (`EvatiLocalDatabase`, `JourneyDao`, `HybridJourneyRepository`, `JourneyHistoryViewModel`, `JourneyHistoryScreen`). |
| `com.evati.detection` | Sudden speed-drop crash detection and 30 s extendable safety timer state machine (`CrashDetectionConfig`, `SpeedDropDetector`, `SafetyTimerManager`). |
| `com.evati.permissions` | Ordered Android runtime permission evaluation (`PermissionPolicy`, `LocationPermissionHelper`). |
| `com.evati.service` | Foreground location monitoring service with `START_STICKY` persistence, AlarmManager deadline fallback, Haversine trip metrics, and throttled `user_locations` sync (`JourneyMonitoringService`, `LocationUpdatesManager`, `NotificationHelper`, `SafetyTimerAlarmScheduler`, `SafetyTimerAlarmReceiver`, `ServiceJourneyLifecycleListener`). |
| `com.evati.alerts` | Base-32 Geohash spatial bounds, Haversine dispatch routing, FCM payload parsing, notification channels, and emergency dispatch (`GeoHashHelper`, `NotificationPayloadParser`, `EvatiFirebaseMessagingService`, `FirebaseEmergencyDispatchRepository`). |
| `com.evati.portal` | Hospital & emergency responder registration, verification status, 24x7 toggle, incoming alerts, and SOS testing (`ProviderVerificationRepository`, `ProviderPortalViewModel`, `ProviderDashboardScreen`, `ProviderRegistrationScreen`). |
| `com.evati.layers` | MapLibre GeoJSON builders and styling layers for accident heatmaps, 1–2 km / 10 km incident circles, and service markers (`SafetyGeoJsonBuilder`, `HotspotHeatmapLayer`, `RecentAccidentLayer`, `ServiceMarkersLayer`). |
| `com.evati.offline` | Room safety cache and 100 km MapLibre `OfflineManager` tile pyramid caching (`SafetyCacheDatabase`, `SafetyCacheDao`, `LocalSafetyDataCache`, `OfflineMapCacheManager`). |
| `com.evati.map` | 100 km OpenFreeMap Safety Map screen, controller, ViewModel, and Part 2/3 live bridges (`LiveDriverLocationAdapter`, `FirestoreSafetyMapDataFeed`, `LiveLocationBinder`, `SafetyMapController`, `SafetyMapViewModel`, `SafetyMapScreen`). |
| `com.evati.ui` | Unified Material 3 theme (`EvatiTheme`), `EvatiNavGraph` (8 routes + foreground `SafetyCheckCountdownOverlay`), `SafetyCheckPromptActivity`, and `ManualSosButtonHandler`. |

### Firebase Backend (`workspace/firebase/`)

- `firestore.rules`: Role-scoped security rules for `drivers`, `vehicles`, `journeys`, `emergency_providers`, `emergency_alerts`, `dispatch_logs`, `user_locations`, and `accident_hotspots`.
- `firestore.indexes.json`: Composite indexes including `(driverUid ASC, startedAtEpochMs DESC)` on `journeys` and geohash spatial range indexes.
- `functions/`: Cloud Functions (`dispatchEmergencyAlert`, `updateAlertStatus`, `verifyProvider`) for nearest verified hospital assignment, 10 km active-driver FCM fan-out, hotspot aggregation, and dispatch audit logging.

---

## Android Studio Setup

1. Open the **`workspace/`** directory in **Android Studio** (Gradle `9.7.1`, AGP `9.5.3` with built-in Kotlin, Kotlin `2.4.0`, KSP `2.3.15`, Room `2.7.1`, `google-services` `4.6.0`, JDK `17+`, `minSdk = 26`, `targetSdk = 35`).
2. Let Gradle sync. `workspace/app/build.gradle.kts` conditionally applies `com.google.gms.google-services` only if `google-services.json` is present, so the project compiles immediately out of the box in **Offline Preview Demo Mode**.
3. To enable live Firebase Auth, Firestore, Cloud Functions, and FCM:
   - Register an Android app in Firebase Console with package name **`com.evati`**.
   - Enable **Authentication → Email/Password** and **Firestore Database** (Standard edition).
   - Copy `workspace/app/google-services.json.example` as a reference, or place your downloaded `google-services.json` at:
     ```text
     workspace/app/google-services.json
     ```
     (`workspace/app/google-services.json` is gitignored so your project config stays local.)
   - Sync Gradle and rebuild.

---

## Firebase CLI Deployment (`workspace/firebase/`)

1. Install dependencies and run backend unit tests:
   ```bash
   cd workspace/firebase/functions
   npm install
   node --test test/geospatial.test.js
   ```
2. Deploy Firestore rules, indexes, and Cloud Functions from `workspace/firebase/`:
   ```bash
   cd workspace/firebase
   firebase login
   firebase use <your-firebase-project-id>
   firebase deploy --only firestore:rules,firestore:indexes,functions
   ```

---

## Build & Verification Commands

Run from `workspace/`:

- **Android unit tests + Debug APK build (Linux/macOS):**
  ```bash
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
  ```
- **Android unit tests + Debug APK build (Windows):**
  ```powershell
  .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
  ```
- **Firebase Cloud Functions geospatial tests:**
  ```bash
  node --test workspace/firebase/functions/test/geospatial.test.js
  ```
