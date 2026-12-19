# Part 3 — Firebase Backend, Hospital/Service Portal & Alert Dispatch

Standalone Android Studio module (`com.evati.part3`) and Firebase backend (`firebase/`) implementing:
- **Cloud Firestore** schemas, security rules, composite indexes, and precision-based **Geohash** spatial indexing.
- **Firebase Cloud Functions (v2)** for automated emergency dispatch, nearest verified hospital lookup, obfuscated proximity alert fan-out (`<= 10 km`), audit logging, and hotspot risk aggregation.
- **Firebase Cloud Messaging (FCM)** client service & notification channels (`evati_hospital_emergency`, `evati_nearby_alert`).
- **Hospital, Ambulance & Emergency Service Provider Portal** built with **Kotlin**, **Jetpack Compose (Material 3)**, **StateFlow**, and **Offline Preview Demo Mode**.

---

## 1. Opening in Android Studio & `google-services.json` Setup

1. Open `workspace/part-3/` as a project in **Android Studio** (JDK 17, compileSdk 35, minSdk 26).
2. To connect a live Firebase project:
   - Create/select your Firebase project and register Android app ID `com.evati.part3`.
   - Download `google-services.json` and place it at `workspace/part-3/app/google-services.json`.
   - `app/build.gradle.kts` automatically applies `com.google.gms.google-services` only when `app/google-services.json` is present, so Gradle syncs cleanly before Firebase setup.
3. Deploy Firestore rules, indexes, and Cloud Functions from `workspace/part-3/firebase/`:
   - Rules: `firebase/firestore.rules`
   - Indexes: `firebase/firestore.indexes.json`
   - Functions (Node.js 24, `firebase-functions` v6, `firebase-admin` v13): `cd firebase/functions && npm install && firebase deploy --only functions,firestore`

---

## 2. Offline Preview Demo Mode

When `app/google-services.json` is absent (`!FirebaseApp.getApps(context).isNotEmpty()`), the app automatically runs in **Offline Preview Demo Mode**:
- **Provider Registration (`ProviderRegistrationScreen`)**: Validates inputs via `ProviderFormValidator`, computes a precision-9 geohash (`GeoHashHelper.encode`), and stores the provider locally with `PENDING` status.
- **Demo Verification Toggle (`ProviderDashboardScreen`)**: Displays a **"Verify Provider (Demo)"** button on any `PENDING` provider card so evaluators can test the `PENDING -> VERIFIED` transition without admin custom claims.
- **24x7 Availability Toggle**: Flips `isAvailable24x7` immediately on the active provider card.
- **Test Automated SOS Dispatch**: Dispatches a simulated crash or manual SOS (`EmergencyDispatchRequest` with driver phone, blood group, vehicle plate, and speed drop) against seeded verified providers, updates incoming alerts, appends `DispatchLogEntry` audit records, and increments `AccidentHotspot` cells.

---

## 3. Firestore Schemas & Security Rules

Canonical schema details live in [firebase/SCHEMA.md](firebase/SCHEMA.md), enforced by [firebase/firestore.rules](firebase/firestore.rules) and indexed by [firebase/firestore.indexes.json](firebase/firestore.indexes.json):

| Collection | Document ID | Purpose |
| --- | --- | --- |
| `emergency_providers/{providerId}` | Auto ID | Hospitals, ambulance fleets, emergency responders, and roadside repair shops (`providerType`, `verificationStatus`, precision-9 `geohash`, `availableServices`, `isAvailable24x7`, `fcmToken`). |
| `emergency_alerts/{alertId}` | Alert ID | Driver telemetry, exact crash coordinates, precision-9 `geohash`, obfuscated `approxLatitude`/`approxLongitude` (~111 m), `triggerSource`, `status`, assigned hospital, and notified user count. |
| `emergency_alerts/{alertId}/dispatch_logs/{logId}` | Log ID | Immutable dispatch audit trail written by Cloud Functions (`HOSPITAL_DISPATCHED`, `PROXIMITY_BROADCAST`, `STATUS_UPDATED`, `NO_HOSPITAL_FOUND`). |
| `user_locations/{uid}` | User Auth UID | Live geohashed coordinates, `isJourneyActive`, `acceptsProximityAlerts`, and `fcmToken` (owner-only read/write). |
| `accident_hotspots/{hotspotId}` | Precision-6 Geohash | Aggregated crash density cells (`incidentCount`, `riskLevel`, `riskScore`, `centerLatitude`, `centerLongitude`). |

---

## 4. Cloud Function Triggers & FCM Channels

Implemented in `firebase/functions/index.js`, `dispatchService.js`, and `geospatial.js`:

- `onEmergencyAlertCreated` (`onDocumentCreated("emergency_alerts/{alertId}")`):
  1. Queries verified `HOSPITAL` providers within `<= 100 km` using geohash query bounds + Haversine sorting and dispatches an FCM high-priority alert to the nearest hospital.
  2. Queries active opted-in users within `<= 10 km` (excluding `driverUid`) and broadcasts an obfuscated `PROXIMITY_EMERGENCY_ALERT` FCM payload (`approxLatitude`, `approxLongitude` — never exact victim coordinates or PII).
  3. Writes `dispatch_logs`, sets alert status to `DISPATCHED`, and upserts `accident_hotspots/{geohash6}`.
- `dispatchEmergencyAlert` (`onCall`): Callable trigger/retry restricted to the owning `driverUid` or an `admin`.
- `verifyProvider` (`onCall`): Admin-only (`request.auth.token.admin === true`) verification status transition (`PENDING`, `VERIFIED`, `REJECTED`, `SUSPENDED`).
- `updateAlertStatus` (`onCall`): Transitions alert status (`ACKNOWLEDGED`, `EN_ROUTE`, `RESOLVED`, `CANCELLED`) for the assigned hospital owner, owning driver, or admin.

Android notification channels created in `EvatiPart3Application` via `EvatiNotificationChannels.ensureChannels(this)`:
- `evati_hospital_emergency` (`IMPORTANCE_HIGH`) — Hospital dispatch notifications.
- `evati_nearby_alert` (`IMPORTANCE_HIGH`) — Nearby driver proximity warnings.

---

## 5. Running Tests

### Cloud Functions (`node --test`)
Run from `workspace/part-3/firebase/functions/`:
```powershell
node --test test\*.test.js
```
Verifies geohash encoding/bounds, antimeridian/polar edge cases, Haversine distance, coordinate obfuscation, nearest verified hospital selection, 10 km user filtering, hotspot risk scoring, and end-to-end dispatch orchestration.

### Android Unit Tests
Open `workspace/part-3/` in Android Studio or run Gradle unit tests:
```powershell
.\gradlew testDebugUnitTest
```
Covers `GeoHashHelperTest` and `EmergencyDispatchCalculatorTest`.

---

## 6. Merge Contracts with Parts 1, 2 & 4

Defined in `com.evati.part3.contract`:
- **Part 1 (`DriverAlertContextProvider`) -> Part 3**: Supplies active `DriverProfile` (name, phone, ICE phone, blood group) and `Vehicle` (id, model, plate, type, color) to construct `EmergencyDispatchRequest`.
- **Part 2 -> Part 3 (`EmergencyDispatchGateway`)**:
  - `dispatchEmergencyAlert(request: EmergencyDispatchRequest): Result<EmergencyDispatchOutcome>`
  - `UserLocationSyncGateway.updateLiveUserLocation(...)` keeps `user_locations/{uid}` synced during active Journey Mode.
- **Part 3 -> Part 4 (`EmergencyDispatchGateway`, `ProviderDirectoryGateway`)**:
  - `observeActiveAlertsNear(lat, lon, radiusKm = 2.0)` for 1–2 km recent accident highlights.
  - `observeHotspotsNear(lat, lon, radiusKm = 100.0)` for 100 km graded red hotspot heatmap layers.
  - `observeVerifiedProvidersNear(lat, lon, radiusKm = 100.0)` and `getVerifiedProvidersInRadius(...)` for verified hospital, ambulance, and roadside repair markers.
