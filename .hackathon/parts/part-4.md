# Part 4: Interactive 100 km Safety Map, Red Hotspots & Offline Caching

**Status:** 🟢 COMPLETED by anshul prajapati at 2026-12-19T21:22:45+05:30

---

### Scope
Implements the dedicated Interactive Safety Map screen using **MapLibre Native for Android** and **OpenFreeMap** vector tiles (`https://tiles.openfreemap.org/styles/liberty`), covering an approximate 100 km radius around the driver's live location without turn-by-turn routing. Displays the driver's live GPS position and heading via `LocationComponent` (consuming live location updates), custom clickable `SymbolLayer` markers for verified hospitals, ambulances, shops, and other registered emergency services, a native `HeatmapLayer` rendering accident hotspots in graded shades of red (darker red = higher incident count/risk), and prominent `CircleLayer`/pulse highlights for recently reported accidents within a 1–2 km radius (plus nearby 10 km emergency alert pins). Implements offline map caching via MapLibre's `OfflineManager` and local Room/JSON persistence of hospital and hotspot GeoJSON data so previously loaded maps and safety markers remain viewable in poor or no-connectivity areas.

### Dependencies
Integrates at merge with Part 2 (live GPS feed into `LocationComponent`) and Part 3 (Firestore verified providers, accident hotspots, and recent incident feeds).

### Files & Folders
Inside `workspace/part-4/`:
- `app/src/main/java/com/evati/part4/map/` (`SafetyMapFragment.kt`, `SafetyMapController.kt`, `LiveLocationBinder.kt`)
- `app/src/main/java/com/evati/part4/layers/` (`HotspotHeatmapLayer.kt`, `RecentAccidentLayer.kt`, `ServiceMarkersLayer.kt`)
- `app/src/main/java/com/evati/part4/offline/` (`OfflineMapCacheManager.kt`, `LocalSafetyDataCache.kt`)
- `app/src/main/java/com/evati/part4/model/` (`MapServicePin.kt`, `HotspotPoint.kt`, `RecentIncidentPin.kt`)
- `app/src/main/res/drawable/` (custom icons for hospital, ambulance, shop/service, accident alert)
- `README.md` (MapLibre Gradle dependency snippet & input data interfaces for merge)

### Acceptance Criteria
- Map renders OpenFreeMap style with live driver location via `LocationComponent` (tracking + free pan/re-center).
- Displays ~100 km safety context around the driver without turn-by-turn navigation clutter.
- `HeatmapLayer` displays accident hotspots in graded red shades (darker red for higher incident density), and `CircleLayer` highlights recent accidents within ~1–2 km prominently.
- `SymbolLayer` marks verified hospitals, ambulances, shops, and emergency services with tap-to-view info (name, contact, services).
- `OfflineManager` caches viewed regions/tiles and local safety data so the map and markers still load and display offline.
- All code is isolated inside `workspace/part-4/`.

### Assigned To
anshul prajapati

### Timestamps
- **Created:** 2026-12-18T01:28:21+05:30
- **Claimed:** 2026-12-19T21:03:38+05:30
- **Completed:** 2026-12-19T21:22:45+05:30

### Notes
- Follow `.gemini/rules/ai-constraints.md`: write all code strictly inside `workspace/part-4/`.
