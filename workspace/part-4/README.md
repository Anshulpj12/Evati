# Evati Part 4 — 100 km Safety Map (MapLibre Native Android + OpenFreeMap)

Part 4 delivers the standalone **100 km Safety Map** module (`com.evati.part4`) built with **MapLibre Native Android `11.8.0`**, **OpenFreeMap** vector tiles, **Jetpack Compose (Material 3)**, and **Room** offline persistence. It renders real-time driver location, graded accident-prone hotspots, 1–2 km immediate accident highlights, 10 km nearby proximity alerts, and verified emergency service providers within a **100 km** safety radius — without turn-by-turn routing overlays.

---

## 1. Gradle & MapLibre `11.8.0` Setup

Configured in [`gradle/libs.versions.toml`](gradle/libs.versions.toml), [`settings.gradle.kts`](settings.gradle.kts), and [`app/build.gradle.kts`](app/build.gradle.kts):

- **Repositories**: `google()` and `mavenCentral()` (no Mapbox token or proprietary Maven repository required).
- **Version Catalog (`libs.versions.toml`)**:
  ```toml
  maplibreSdk = "11.8.0"
  maplibre-sdk = { group = "org.maplibre.gl", name = "android-sdk", version.ref = "maplibreSdk" }
  ```
- **App Dependency (`app/build.gradle.kts`)**:
  ```kotlin
  implementation(libs.maplibre.sdk)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)
  ```
- **Initialization (`EvatiPart4Application.kt`)**:
  `MapLibre.getInstance(this)` is called in `Application.onCreate()` **before** any `MapView` or `OfflineManager` instance is created.
- **Permissions (`AndroidManifest.xml`)**:
  `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_FINE_LOCATION`, and `ACCESS_COARSE_LOCATION`.

---

## 2. OpenFreeMap Style & MapLibre Source / Layer IDs

- **Style URL**: `Part4Constants.OPENFREEMAP_STYLE_URL` = `"https://tiles.openfreemap.org/styles/liberty"`
- **Layer Stack** (bottom to top inside `SafetyMapController`):

| Layer Component | GeoJSON Source ID | MapLibre Layer ID(s) | Purpose |
| --- | --- | --- | --- |
| `HotspotHeatmapLayer` | `evati-hotspots-source` | `evati-hotspots-heatmap` | Graded crimson `HeatmapLayer` weighted by `riskScore` (`[0.15, 1.0]`). Light red → dark crimson (`rgba(110, 0, 0, 0.96)`). |
| `RecentAccidentLayer` | `evati-recent-incidents-source` | `evati-nearby-10km-alerts-circle`<br>`evati-recent-accidents-halo`<br>`evati-recent-accidents-circle` | 2–10 km amber alerts (`distanceKm <= 10.0`), translucent red pulse halo, and crimson core marker for 1–2 km immediate hazards (`isImmediateHazard == true`). |
| `ServiceMarkersLayer` | `evati-services-source` | `evati-services-symbol` | `SymbolLayer` for `HOSPITAL`, `AMBULANCE`, `SHOP`, and `EMERGENCY_SERVICE` pins using `VectorDrawable`-to-`ARGB_8888` bitmap registration (`icon-hospital`, `icon-ambulance`, `icon-shop`, `icon-emergency-service`). |
| `LiveLocationBinder` | MapLibre `LocationComponent` | Built-in `LocationComponent` | `RenderMode.COMPASS`, `useDefaultLocationEngine(false)`, updated via `forceLocationUpdate(androidLocation)` with `SecurityException`-safe permission checks and optional `LocationManager` fallback. |

- **Tap Hit-Testing**: `SafetyMapController` registers `OnMapClickListener` using a `24f`-pixel padded `RectF` around the tap point and queries `ServiceMarkersLayer.LAYER_ID`, `RecentAccidentLayer.RECENT_CIRCLE_LAYER_ID`, and `RecentAccidentLayer.NEARBY_ALERT_CIRCLE_LAYER_ID` to open the Material 3 `ModalBottomSheet` (including `Intent.ACTION_DIAL` for service providers).

---

## 3. 100 km Offline Caching Guide

Part 4 provides dual-layer offline resilience (vector basemap tiles + structured Room safety markers):

1. **MapLibre Vector Tile Cache (`OfflineMapCacheManager`)**:
   - Computes a `100 km` Web Mercator bounding box around the driver via `computeBoundingBox(centerLat, centerLng, 100.0)` (`Part4Constants.SAFETY_MAP_COVERAGE_KM`).
   - Uses `OfflineTilePyramidRegionDefinition` with `MIN_ZOOM = 6.0` and `MAX_ZOOM = 12.0` so a 100 km radius stays safely below MapLibre's default 6,000-tile cap while keeping highway and arterial road detail.
   - Reports download progress (`0..100%`), cached bytes, and region metadata (`OfflineRegionMetaEntity`) to `SafetyMapViewModel`.
   - Triggered from the bottom HUD **Cache 100 km** button (`download100KmOfflineCache()`).
2. **Local Safety Data Cache (`SafetyCacheDatabase` + `LocalSafetyDataCache`)**:
   - Persists `cached_services`, `cached_hotspots`, `cached_incidents`, and `offline_region_meta` in Room (`evati_part4_safety_cache.db`).
   - On launch, `SafetyMapViewModel` loads the Room snapshot immediately (seeding realistic demo safety data on first launch when empty) so the map is usable offline right away.
   - Users can toggle **Offline Mode** from the top HUD chip (`toggleOfflinePreviewMode()`) to verify fallback rendering from the Room snapshot without network updates.

---

## 4. Merge Integration Contracts (Part 2 & Part 3)

Part 4 exposes clean, decoupled interfaces in `com.evati.part4.contract` (`Part4IntegrationContracts.kt`) so the unified app can plug in live streams via `SafetyMapViewModel.Factory`:

### 4.1 Part 2 → `LiveDriverLocationFeed`
- Implement `LiveDriverLocationFeed.locationUpdates: StateFlow<SafetyLocationUpdate?>` from Part 2's active journey GPS / sensor tracker.
- Every emitted `SafetyLocationUpdate(latitude, longitude, bearingDegrees, speedKmh, accuracyMeters, timestampMs)` automatically:
  - Updates the MapLibre `LocationComponent` puck via `LiveLocationBinder.pushDriverLocation(...)`.
  - Re-filters services, hotspots, and incidents within `100 km` (`Part4Constants.SAFETY_MAP_COVERAGE_KM`).
  - Recomputes `immediateHazardCount` (`<= 2.0 km`), `nearby10KmAlertCount` (`<= 10.0 km`), and `nearestHazardKm`.

### 4.2 Part 3 → `SafetyMapDataFeed` (Firestore Collections)
Implement `SafetyMapDataFeed` backed by Part 3's Cloud Firestore collections:

| `SafetyMapDataFeed` Flow | Firestore Collection (Part 3) | Mapping Notes |
| --- | --- | --- |
| `verifiedProviders: StateFlow<List<MapServicePin>>` | `emergency_providers` | Query `verificationStatus == "VERIFIED"` within precision-3 geohash bounds (~100 km). Map `providerType` (`HOSPITAL`, `AMBULANCE`, `REPAIR_SHOP`, `EMERGENCY_SERVICE`) to `ServiceCategory` (`HOSPITAL`, `AMBULANCE`, `SHOP`, `EMERGENCY_SERVICE`), `contactNumber`, `availableServices`, `address`. |
| `hotspots: StateFlow<List<HotspotPoint>>` | `accident_hotspots` | Query precision-6 hotspot cells within ~100 km (`geohash` prefix / precision-3 bounds). Map `centerLatitude`, `centerLongitude`, `incidentCount`, `riskScore`, `lastUpdatedMs` (`updatedAtEpochMs`). |
| `recentIncidents: StateFlow<List<RecentIncidentPin>>` | `emergency_alerts` | Query active/recent alerts (`status` in `CREATED`, `DISPATCHED`, `ACKNOWLEDGED`, `EN_ROUTE`). Use `approxLatitude` / `approxLongitude` (~111 m obfuscated coordinates for privacy-safe driver map display) and `createdAtEpochMs`. |

### 4.3 Host Actions → `SafetyMapHostActions`
Pass an optional `SafetyMapHostActions` implementation into `SafetyMapScreen(...)` to hook:
- `onBackClick()` — pop back to Part 1/Part 2 dashboard.
- `onCallEmergencyProvider(contactNumber)` — log/analytics hook alongside `Intent.ACTION_DIAL`.
- `onTriggerManualSos()` — optional host SOS escalation hook.

---

## 5. Verification

- JVM unit tests under `app/src/test/java/com/evati/part4/layers/`:
  - `RadiusFilterTest.kt`: validates Haversine calculations and inclusive `1–2 km`, `10 km`, and `100 km` radius filtering.
  - `SafetyGeoJsonBuilderTest.kt`: validates GeoJSON `[longitude, latitude]` coordinate ordering, normalized hotspot weights, `isImmediateHazard` flagging, and service metadata properties.
- Run tests in Android Studio or with a Gradle wrapper (`./gradlew testDebugUnitTest`).
