# Part 3: Firebase Backend, Hospital/Service Portal & Alert Dispatch

**Status:** 🟢 COMPLETED by anshul prajapati at 2026-12-19T21:22:45+05:30

---

### Scope
Implements the Firebase backend configuration (Firestore schemas, security rules, Geohash/GeoFire geospatial indexing, Cloud Functions, and Firebase Cloud Messaging setup) together with the Android Hospital, Ambulance & Emergency Service Provider Portal. Enables hospitals, ambulance services, and emergency responders to register and submit verification details (name, GPS location, contact number, available services), view incoming nearby emergencies, and update incident status. Implements the automated emergency alert pipeline: receives the affected driver's GPS coordinates, registered mobile number, and vehicle details; locates the nearest verified registered hospital; sends an emergency alert to that hospital; and broadcasts proximity notifications via FCM/Firestore to registered Evati users within an approximate 10 km radius so nearby drivers/passersby can view the approximate incident location and assist.

### Dependencies
Coordinates via shared Firestore schema with Part 1 (driver/vehicle records), Part 2 (SOS trigger payload), and Part 4 (verified hospital/service markers, accident hotspots, and 1–2 km / 10 km incident feeds).

### Files & Folders
Inside `workspace/part-3/`:
- `firebase/functions/` (`index.js` or `src/index.ts`, `package.json` — nearest hospital lookup, 10 km user alert broadcast, hotspot aggregation)
- `firebase/` (`firestore.rules`, `firestore.indexes.json`, `SCHEMA.md`)
- `app/src/main/java/com/evati/part3/model/` (`EmergencyProvider.kt`, `EmergencyAlert.kt`, `AccidentHotspot.kt`)
- `app/src/main/java/com/evati/part3/portal/` (`ProviderRegistrationActivity.kt`, `ProviderDashboardActivity.kt`, `ProviderVerificationRepository.kt`)
- `app/src/main/java/com/evati/part3/alerts/` (`EmergencyDispatchRepository.kt`, `EvatiFirebaseMessagingService.kt`, `GeoHashHelper.kt`)
- `README.md` (Firestore collection names, FCM payload structure, and Cloud Function endpoints)

### Acceptance Criteria
- Hospitals, ambulance services, and emergency providers can register with name, location, contact number, and available services, and persist to Firestore with verification status.
- Automated alert dispatch collects driver GPS, phone number, and vehicle details, finds the nearest verified hospital, and logs/dispatches the hospital notification.
- Nearby registered users within ~10 km receive an FCM/Firestore emergency notification with approximate incident coordinates.
- Firestore rules, indexes, and geohash queries support 100 km map queries and 1–2 km recent accident lookups.
- All code is isolated inside `workspace/part-3/`.

### Assigned To
anshul prajapati

### Timestamps
- **Created:** 2026-12-18T01:28:21+05:30
- **Claimed:** 2026-12-19T21:03:38+05:30
- **Completed:** 2026-12-19T21:22:45+05:30

### Notes
- Follow `.gemini/rules/ai-constraints.md`: write all code strictly inside `workspace/part-3/`.
