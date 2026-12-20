# Part 1: Driver Auth, Home Dashboard & Journey History

**Status:** 🟢 COMPLETED by anshul prajapati at 2026-12-20T16:33:59+05:30

---

### Scope
Implements the core Android entry point, Firebase Authentication flow for drivers (sign up, login, session persistence), driver profile and registered vehicle management synced with Cloud Firestore, and the Home Dashboard displaying the driver's profile, vehicle details, current journey status, Journey Mode activation toggle, and road-safety status. Also implements Journey History persistence (local Room/SQLite + Firestore) and UI so drivers can view past journeys including starting location, ending location, total distance travelled, journey duration, and speed statistics. Defines clean Kotlin data models and repository interfaces (`DriverProfile`, `Vehicle`, `JourneyRecord`) for smooth integration during merge.

### Dependencies
None (defines core driver, vehicle, and journey history contracts used during merge).

### Files & Folders
Inside `workspace/part-1/`:
- `app/src/main/java/com/evati/part1/model/` (`DriverProfile.kt`, `Vehicle.kt`, `JourneyRecord.kt`)
- `app/src/main/java/com/evati/part1/auth/` (`LoginActivity.kt` / composable, `RegisterActivity.kt`, `AuthRepository.kt`)
- `app/src/main/java/com/evati/part1/dashboard/` (`HomeDashboardFragment.kt` / screen, `ProfileVehicleFragment.kt`)
- `app/src/main/java/com/evati/part1/history/` (`JourneyHistoryFragment.kt`, `JourneyHistoryAdapter.kt`, `JourneyDao.kt`, `JourneyDatabase.kt`)
- `app/src/main/res/layout/` (layouts & navigation/UI resources if using XML Views)
- `README.md` (Firebase collection schema & Kotlin interface contract for merge)

### Acceptance Criteria
- Driver can register, log in, and stay signed in via Firebase Auth.
- Driver profile (name, phone number, emergency contact) and vehicle details (model, plate number, type) save to and load from Cloud Firestore.
- Home Dashboard displays profile info, vehicle details, current journey status, and a working Journey Mode start/stop toggle.
- Journey History displays recorded trips with start location, end location, distance, duration, and speed stats (backed by local Room cache + Firestore).
- All code is isolated inside `workspace/part-1/`.

### Assigned To
anshul prajapati

### Timestamps
- **Created:** 2026-12-18T01:28:21+05:30
- **Claimed:** 2026-12-18T01:56:01+05:30
- **Completed:** 2026-12-20T16:33:59+05:30

### Notes
- Follow `.gemini/rules/ai-constraints.md`: write all code strictly inside `workspace/part-1/`.
