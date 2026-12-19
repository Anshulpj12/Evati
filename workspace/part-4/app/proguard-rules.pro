# Part 4 ProGuard rules
-keep class com.evati.part4.model.** { *; }
-keep class com.evati.part4.contract.** { *; }
-keep class com.evati.part4.offline.** { *; }

# MapLibre Native Android SDK
-dontwarn org.maplibre.**
-keep class org.maplibre.android.** { *; }
