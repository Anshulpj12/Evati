# Part 1 — Driver Auth, Home Dashboard & Journey History

Standalone Android Studio module (`com.evati.part1`) built with **Kotlin**, **Jetpack Compose (Material 3)**, **Room**, and **Firebase Auth + Cloud Firestore**.

## Opening in Android Studio
1. Open `workspace/part-1/` as a project in **Android Studio**.
2. To connect your live Firebase project, download `google-services.json` from Firebase Console and place it at `workspace/part-1/app/google-services.json`.
   - `app/build.gradle.kts` applies `com.google.gms.google-services` automatically when `google-services.json` exists.
   - Without `google-services.json`, the app still builds and supports **Preview Offline Demo Mode** on the login screen.

## Implemented Features
- **Driver Authentication** (`com.evati.part1.auth`): Email/password login, driver registration (persists initial `DriverProfile` to Firestore), password reset, session observation, and input validation (`AuthValidator`).
- **Home Dashboard & Vehicle Management** (`com.evati.part1.dashboard`): Displays driver profile, active vehicle details, Journey & Safety Status card, **Activate Journey Mode / End Journey** toggle, and Profile/Vehicle CRUD (`ProfileVehicleScreen`).
- **Offline-First Journey History** (`com.evati.part1.history`): Room SQLite (`EvatiLocalDatabase`, `JourneyDao`) synced with Firestore `journeys` collection, displaying cumulative stats (trips, distance, duration, peak speed) and per-trip cards.

## Firestore Schema & Merge Contracts
- `drivers/{uid}` → `DriverProfile`
- `drivers/{uid}/vehicles/{vehicleId}` → `Vehicle`
- `journeys/{journeyId}` → `JourneyRecord`
- Integration interfaces in `com.evati.part1.contract.Part1IntegrationContracts`:
  - `JourneyLifecycleListener` (for Part 2 Foreground Service start/stop)
  - `DriverAlertContextProvider` (for Part 3 emergency alert payload)
  - `JourneyHistorySink` (for Part 2 to save GPS-measured completed trips)
  - `JourneyTelemetryBridge` (for live speed & service state display)
