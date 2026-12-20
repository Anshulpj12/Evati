# Evati Unified ProGuard Rules
-keep class com.evati.model.** { *; }
-keep class com.evati.contract.** { *; }
-keep class com.evati.detection.** { *; }

# Room entities and offline cache models
-keep class com.evati.history.** { *; }
-keep class com.evati.offline.** { *; }
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# MapLibre Native Android SDK & GeoJSON
-dontwarn org.maplibre.**
-keep class org.maplibre.android.** { *; }
-keep class org.maplibre.geojson.** { *; }
