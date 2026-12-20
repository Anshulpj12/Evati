# Evati — Driver Safety, Crash Detection & Emergency Dispatch

Evati (`com.evati`) is an Android + Firebase road safety platform that continuously monitors active journeys, detects sudden crash-like speed drops with a 30-second extendable safety check, automatically dispatches the nearest verified hospital and alerts nearby drivers within ~10 km, and renders an offline-capable 100 km safety map with accident hotspots.

---

## Key Features

- **Driver Auth, Profile & Garage**: Firebase Email/Password authentication, driver & emergency contact profile, vehicle management, and Offline Preview Demo Mode when `google-services.json` is absent.
- **Background GPS Crash Detection**: Foreground location monitoring service (`START_STICKY` + AlarmManager fallback) detecting sudden speed drops from highway speeds, triggering a 30-second safety countdown (with +1 min extend and auto-cancel if movement resumes).
- **Automated & Manual SOS Dispatch**: Routes emergency alerts to the nearest verified hospital (up to 100 km) and broadcasts obfuscated proximity warnings (~111 m rounding) to active drivers within ~10 km, backed by Firestore + Cloud Functions (v2) + FCM.
- **Emergency Provider Portal**: Registration, verification status, 24×7 availability toggle, incoming alert management, and SOS testing for hospitals, ambulances, emergency services, and repair shops.
- **100 km Interactive Safety Map & Offline Cache**: MapLibre + OpenFreeMap map displaying live location, shaded red accident hotspot heatmaps, 1–2 km recent incident highlights, verified service pins, and Room + MapLibre `OfflineManager` caching.
- **Journey History**: Offline-first Room + Firestore trip logs with distance, duration, and speed metrics.

---

## Repository Structure

```text
Evati/
├── workspace/
│   ├── app/                          # Unified Android app (applicationId = "com.evati")
│   │   ├── google-services.json.example
│   │   └── src/main/java/com/evati/  # auth, dashboard, history, detection, permissions,
│   │                                 # service, alerts, portal, layers, offline, map, ui
│   ├── firebase/                     # Firestore rules, composite indexes, schema & Cloud Functions
│   │   ├── SCHEMA.md
│   │   ├── firestore.rules
│   │   ├── firestore.indexes.json
│   │   └── functions/
│   ├── gradle/                       # Version catalog & Gradle wrapper
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   └── README.md                     # Detailed module & package reference
├── .hackathon/                       # Project plan, registry, merge plan & activity log
└── .gitignore
```

For the full package breakdown and merge architecture, see [workspace/README.md](workspace/README.md) and [.hackathon/merged/MERGE_PLAN.md](.hackathon/merged/MERGE_PLAN.md).

---

## Tech Stack

- **Android**: Kotlin `2.4.0`, Jetpack Compose (Material 3), Navigation Compose, Room `2.7.1` (KSP `2.3.15`), Google Play Services Location, MapLibre Native Android SDK `11.8.0`
- **Build**: Gradle `9.7.1`, Android Gradle Plugin `9.5.3` (built-in Kotlin), `google-services` `4.6.0`, JDK `17+`, `minSdk = 26`, `targetSdk = 35`
- **Backend**: Firebase Auth (Email/Password), Cloud Firestore, Firebase Cloud Messaging (HTTP v1), Cloud Functions v2 (Node 24)

---

## Getting Started

### 1. Android Studio Setup

1. Open the **`workspace/`** directory in **Android Studio** (not the repository root) so Gradle syncs `:app` directly.
2. Let Gradle sync. The app compiles out of the box in **Offline Preview Demo Mode** because `workspace/app/build.gradle.kts` applies `com.google.gms.google-services` only when `google-services.json` exists.

### 2. Firebase Configuration

1. Create a Firebase project and register an Android app with package name **`com.evati`**.
2. Enable **Authentication → Email/Password** and **Firestore Database** (Standard edition, production mode).
3. Download `google-services.json` and place it at:
   ```text
   workspace/app/google-services.json
   ```
   *(This file is gitignored; see `workspace/app/google-services.json.example` for the expected structure.)*
4. Sync Gradle and rebuild.

### 3. Build & Test

Run from `workspace/`:

```powershell
# Windows
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

```bash
# Linux / macOS
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is generated at `workspace/app/build/outputs/apk/debug/app-debug.apk`.

### 4. Firebase Backend Deployment (Optional)

Run the backend tests and deploy Firestore rules & indexes (add `,functions` only if your project is on the Blaze plan):

```bash
cd workspace/firebase/functions
npm install
node --test test/geospatial.test.js

cd ..
firebase login
firebase use <your-firebase-project-id>
firebase deploy --only firestore:rules,firestore:indexes
```

---

## Team

- **Anshul Prajapati** — Parts 1, 3 & 4 (Auth, Dashboard, Journey History, Firebase Backend & Provider Portal, 100 km Safety Map & Offline Caching) & Integration Merge
- **Kaushik** — Part 2 (Background GPS Monitoring, Crash Detection & Safety Timer)
