# Evati Cloud Firestore Schema & Backend Architecture

This document defines the canonical Cloud Firestore schema, security model, composite indexes, geospatial indexing strategy, and Firebase Cloud Functions (v2) for Evati.

## 1. Geohash Precision & Privacy Strategy

- **Document Geohash (`precision = 9`)**: ~4.77 m × 4.77 m cell stored on `emergency_providers`, `emergency_alerts`, and `user_locations`.
- **Hotspot Aggregation Cell (`precision = 6`)**: ~1.22 km × 0.61 km cell used as `accident_hotspots/{hotspotId}`.
- **Query Cell Precisions** (`geohashQueryBounds(lat, lon, radiusKm)`):
  - `radiusKm <= 2.0` → precision `5` (Part 4 1–2 km recent accident feed)
  - `radiusKm <= 25.0` → precision `4` (Part 3 10 km nearby user proximity broadcast)
  - `radiusKm <= 150.0` → precision `3` (Part 3 100 km verified hospital lookup & Part 4 100 km hotspot map)
  - `radiusKm > 150.0` → precision `2`
- **Coordinate Obfuscation**: `obfuscateCoordinates(lat, lon)` rounds coordinates to 3 decimal places (~111 m resolution) into `approxLatitude` and `approxLongitude`. Nearby user `PROXIMITY_EMERGENCY_ALERT` FCM payloads include only `approxLatitude` and `approxLongitude` (never exact driver coordinates or PII).

---

## 2. Canonical Collections

### 2.1 `emergency_providers/{providerId}`

Registered hospitals, ambulance services, emergency responders, and repair shops.

| Field | Type | Description |
| --- | --- | --- |
| `providerId` | `string` | Document ID |
| `ownerUid` | `string` | Firebase Auth UID of the provider account |
| `name` | `string` | Facility / provider display name |
| `providerType` | `string` | Enum: `HOSPITAL`, `AMBULANCE`, `EMERGENCY_SERVICE`, `REPAIR_SHOP` |
| `contactNumber` | `string` | 24x7 emergency contact phone |
| `email` | `string` | Provider contact email |
| `address` | `string` | Physical street address |
| `latitude` | `number` | WGS84 latitude `[-90, 90]` |
| `longitude` | `number` | WGS84 longitude `[-180, 180]` |
| `geohash` | `string` | Precision-9 geohash |
| `availableServices` | `string[]` | e.g. `["TRAUMA_CARE", "ICU", "AMBULANCE"]` |
| `verificationStatus` | `string` | Enum: `PENDING`, `VERIFIED`, `REJECTED`, `SUSPENDED` |
| `isAvailable24x7` | `boolean` | Whether provider accepts 24x7 emergency dispatches |
| `fcmToken` | `string \| null` | Firebase Cloud Messaging registration token |
| `createdAtEpochMs` | `number` | Creation timestamp (UTC epoch ms) |
| `updatedAtEpochMs` | `number` | Last update timestamp (UTC epoch ms) |

### 2.2 `emergency_alerts/{alertId}`

Emergency alerts triggered automatically after crash-detection countdown expiry or manually via SOS.

| Field | Type | Description |
| --- | --- | --- |
| `alertId` | `string` | Document ID |
| `driverUid` | `string` | Firebase Auth UID of the driver |
| `driverName` | `string` | Driver full name |
| `driverPhone` | `string` | Driver contact phone |
| `emergencyContactPhone` | `string` | Driver's ICE / emergency contact phone |
| `bloodGroup` | `string` | Driver blood group |
| `vehicleId` | `string` | Registered vehicle ID |
| `vehicleModel` | `string` | Vehicle make/model |
| `vehiclePlate` | `string` | Vehicle license plate |
| `vehicleType` | `string` | Vehicle category (e.g. `CAR`, `MOTORCYCLE`) |
| `vehicleColor` | `string` | Vehicle color |
| `triggerSource` | `string` | Enum: `AUTO_TIMER_EXPIRED`, `MANUAL_SOS` |
| `speedBeforeDropKmh` | `number` | Speed prior to impact/drop (km/h) |
| `speedAfterDropKmh` | `number` | Speed after impact/drop (km/h) |
| `latitude` | `number` | Exact crash WGS84 latitude |
| `longitude` | `number` | Exact crash WGS84 longitude |
| `geohash` | `string` | Precision-9 geohash |
| `approxLatitude` | `number` | Obfuscated latitude (~111 m) for proximity broadcasts |
| `approxLongitude` | `number` | Obfuscated longitude (~111 m) for proximity broadcasts |
| `status` | `string` | Enum: `CREATED`, `DISPATCHED`, `ACKNOWLEDGED`, `EN_ROUTE`, `RESOLVED`, `CANCELLED` |
| `assignedHospitalId` | `string \| null` | Assigned verified provider ID |
| `assignedHospitalName` | `string \| null` | Assigned provider name |
| `assignedHospitalDistanceKm` | `number \| null` | Haversine distance to assigned provider (km) |
| `notifiedUserCount` | `number` | Count of nearby users notified via FCM |
| `createdAtEpochMs` | `number` | Creation timestamp (UTC epoch ms) |
| `updatedAtEpochMs` | `number` | Last update timestamp (UTC epoch ms) |

### 2.3 `emergency_alerts/{alertId}/dispatch_logs/{logId}`

Immutable audit trail written exclusively by Cloud Functions (Admin SDK).

| Field | Type | Description |
| --- | --- | --- |
| `logId` | `string` | Document ID |
| `alertId` | `string` | Parent alert ID |
| `eventType` | `string` | Enum: `HOSPITAL_DISPATCHED`, `PROXIMITY_BROADCAST`, `STATUS_UPDATED`, `NO_HOSPITAL_FOUND` |
| `targetProviderId` | `string \| null` | Target provider ID (if applicable) |
| `targetProviderName` | `string \| null` | Target provider name (if applicable) |
| `distanceKm` | `number \| null` | Distance or search radius in km |
| `notifiedUserCount` | `number` | Users notified in this event |
| `actorUid` | `string` | `"SYSTEM"` or caller Auth UID |
| `details` | `string` | Human-readable event summary |
| `createdAtEpochMs` | `number` | Event timestamp (UTC epoch ms) |

### 2.4 `user_locations/{uid}`

Live location and alert opt-in state for active users. Only readable/writable by owner `uid`.

| Field | Type | Description |
| --- | --- | --- |
| `uid` | `string` | Document ID (Firebase Auth UID) |
| `fcmToken` | `string \| null` | User's FCM token |
| `latitude` | `number` | Current WGS84 latitude |
| `longitude` | `number` | Current WGS84 longitude |
| `geohash` | `string` | Precision-9 geohash |
| `isJourneyActive` | `boolean` | Whether user has active journey mode enabled |
| `acceptsProximityAlerts` | `boolean` | Opt-in flag for 10 km proximity alerts |
| `updatedAtEpochMs` | `number` | Last location update timestamp (UTC epoch ms) |

### 2.5 `accident_hotspots/{hotspotId}`

Aggregated crash density cells where `hotspotId` is the precision-6 geohash string. Maintained solely by Cloud Functions (Admin SDK).

| Field | Type | Description |
| --- | --- | --- |
| `hotspotId` | `string` | Document ID (precision-6 geohash) |
| `geohash` | `string` | Precision-6 geohash |
| `centerLatitude` | `number` | Cell center latitude |
| `centerLongitude` | `number` | Cell center longitude |
| `incidentCount` | `number` | Cumulative incident count in cell |
| `riskLevel` | `string` | Enum: `LOW` (`1..2`), `MODERATE` (`3..5`), `HIGH` (`6..9`), `CRITICAL` (`>=10`) |
| `riskScore` | `number` | Normalized score `min(1.0, incidentCount / 10)` |
| `lastIncidentAtEpochMs` | `number` | Timestamp of latest incident (UTC epoch ms) |
| `updatedAtEpochMs` | `number` | Last update timestamp (UTC epoch ms) |

### 2.6 Part 1 Integration Collections (Protected in `firestore.rules`)

- `drivers/{uid}` (and `drivers/{uid}/vehicles/{vehicleId}`): Owner-only read/write.
- `vehicles/{vehicleId}`: Read/write restricted to `driverUid == request.auth.uid`.
- `journeys/{journeyId}`: Read/write restricted to `driverUid == request.auth.uid`.

---

## 3. Cloud Functions (`firebase-functions/v2`)

| Function | Trigger | Auth | Responsibility |
| --- | --- | --- | --- |
| `onEmergencyAlertCreated` | `onDocumentCreated("emergency_alerts/{alertId}")` | System | Dispatches nearest verified hospital (`<= 100 km`), broadcasts obfuscated proximity alert (`<= 10 km`), logs `dispatch_logs`, updates alert status to `DISPATCHED`, and upserts `accident_hotspots/{geohash6}`. |
| `dispatchEmergencyAlert` | `onCall` | Alert `driverUid` or `admin` | Explicit callable trigger/retry for `processEmergencyAlertDispatch`. |
| `verifyProvider` | `onCall` | Custom claim `admin == true` | Updates `emergency_providers/{providerId}.verificationStatus`. |
| `updateAlertStatus` | `onCall` | Assigned hospital `ownerUid`, alert `driverUid`, or `admin` | Updates `emergency_alerts/{alertId}.status` and appends `STATUS_UPDATED` dispatch log. |
