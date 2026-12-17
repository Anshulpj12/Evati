# 📋 Project Plan

> Filled from `.hackathon/context/1content.md` and user specification.

---

## Project Name
Evati — Road Safety, Automatic Accident Detection & Emergency Response Android App

## Project Type
Team Android Application Project (Android Studio)

## Project Description
Evati is an Android road-safety and emergency-response application designed to continuously monitor a driver's journey, automatically detect potential accidents via sudden speed drops, and rapidly coordinate assistance with nearby registered hospitals, emergency service providers, and nearby app users. Unlike navigation apps (e.g., Google Maps) that focus on turn-by-turn routing, Evati focuses on live situational road safety, offline-cached safety maps, accident hotspot awareness, and automated emergency dispatch.

## Tech Stack
- **Mobile App**: Android (Android Studio — Kotlin, Jetpack Compose / XML Views, Android Foreground Service for continuous background GPS/speed monitoring, Room/SQLite for local journey & cache metadata)
- **Maps & Location**: Android `FusedLocationProviderClient` (GPS speed & live coordinates) + **MapLibre Native for Android** with **OpenFreeMap** vector tiles (`OfflineManager` for offline tile caching, `LocationComponent` for live driver puck, `HeatmapLayer` & `CircleLayer` for graded red accident hotspots and 1–2 km recent alerts, `SymbolLayer` for registered hospitals, shops & emergency services)
- **Backend (Firebase)**:
  - **Firebase Authentication** — Driver and hospital/emergency provider accounts
  - **Cloud Firestore** (with Geohashes / GeoFire) — Driver profiles, vehicles, verified hospitals, accident reports/hotspots, journey history, and geospatial radius queries (nearest hospital, 1–2 km recent incidents, 10 km nearby users, 100 km safety map)
  - **Cloud Functions for Firebase** — Server-side emergency dispatch logic (nearest hospital lookup & 10 km nearby-user alert fan-out)
  - **Firebase Cloud Messaging (FCM)** — Real-time emergency push notifications to hospitals and nearby drivers

## Features
1. **Driver Authentication & Home Dashboard**
   - Driver login/authentication.
   - Home screen displaying driver profile information, registered vehicle details, current journey status, and road-safety status/information.
2. **Journey Mode & Continuous Background GPS Monitoring**
   - Explicit Journey Mode activation before starting a trip.
   - Continuous background monitoring of vehicle speed and GPS location via Android Foreground Service even when the app is minimized or switched away from.
3. **Automatic Sudden-Deceleration Detection & Safety Timer**
   - Continuously tracks speed using phone GPS (e.g., cruising at 60–100+ km/h) and detects sudden significant speed drops as a potential emergency.
   - Automatically triggers a **30-second countdown timer** with an interactive notification asking if the driver is safe or needs help.
   - **Auto-cancel**: Stops the timer and resumes normal monitoring if the driver starts moving again and speed returns to normal within the window.
   - **Extend option**: Allows extending the timer by **+1 minute** if the driver needs more time to respond.
   - **Auto-escalation & Manual SOS**: Triggers the emergency alert automatically on timer expiry, plus a manual SOS button to trigger immediately without waiting.
4. **Automated Emergency Alert Dispatch**
   - Collects driver's current GPS coordinates, registered mobile number, vehicle details, and relevant safety context.
   - Identifies the **nearest registered hospital** and dispatches an emergency alert with live location.
   - Broadcasts an emergency proximity alert to other registered Evati users within an approximate **10 km radius** so nearby drivers/passersby can view the approximate incident location on the map and assist if possible.
5. **Interactive Safety Map (~100 km Coverage) & Offline Map Caching**
   - Dedicated map view covering ~100 km around the driver's current location (no turn-by-turn routing).
   - Displays live driver location, verified registered hospitals, emergency services, accident-prone hotspots, and recently reported accidents.
   - **Risk-graded hotspot visualization**: Accident-prone zones marked in **red**, with **darker shades of red** indicating higher incident frequency/risk.
   - **Immediate hazard highlighting**: Recent accidents within a **1–2 km radius** highlighted prominently.
   - **Map caching**: Stores previously loaded map data/tiles while online so maps remain viewable in poor or no-internet areas.
6. **Hospital, Ambulance & Emergency Service Provider Portal**
   - Registration and verification flow for hospitals, ambulance services, and emergency responders.
   - Stores hospital/provider name, location, contact number, and available services.
   - Displays verified providers on the map and enables them to receive nearby emergency alerts.
7. **Journey History**
   - Logs and displays past trips including starting location, ending location, total distance travelled, journey duration, and speed statistics.

## Architecture
- **Android Client (Android Studio)**:
  - Auth & Profile/Vehicle module
  - Home Dashboard & Journey History UI
  - Background Location & Crash-Detection Foreground Service + 30s/1m Notification Timer
  - Interactive Safety Map & Offline Tile Cache module
  - Hospital/Emergency Provider registration & alert-receiver views
- **Firebase Backend**:
  - Firebase Auth (Driver & Hospital/Emergency Provider authentication + role claims)
  - Cloud Firestore + GeoFire/Geohashes (Drivers, Vehicles, Journey History, Verified Hospitals, Incidents/Hotspots, Live User Locations)
  - Cloud Functions (Automated alert dispatch: find nearest verified hospital + query users within 10 km + aggregate accident hotspots)
  - Firebase Cloud Messaging (FCM) for high-priority emergency notifications

## Requirements
- Must run reliably in the background on Android (Foreground Service with persistent notification, battery/location permission handling).
- No turn-by-turn routing required; map must support offline caching for low-connectivity roads.
- Clear distinction between driver users and verified hospital/emergency service providers.
- Clean modular separation so team members can build parts independently in `workspace/part-X/` before merging into an Android Studio project.

## Team Size
4 members

## Deadline
<!-- Not yet specified -->

## Additional Notes
- Source specification: `.hackathon/context/1content.md`
- Next step: Run `split` when ready (specify how many parts to divide the project into).



