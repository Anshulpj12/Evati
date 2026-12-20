# Part 2: Background GPS Monitoring, Crash Detection & Safety Timer

**Status:** 🟢 COMPLETED by Kaushik at 2026-12-20T16:33:59+05:30

---

### Scope
Implements the continuous background GPS and speed-monitoring engine using `FusedLocationProviderClient` inside an Android Foreground Service with a persistent notification so tracking remains active even when the app is minimized or the driver switches to another app. Continuously monitors vehicle speed (e.g., 60–100+ km/h cruising) and detects sudden significant speed drops as potential accident events. Upon detection, starts a 30-second countdown timer with an interactive notification and safety confirmation screen asking if the driver is safe or needs assistance—automatically cancelling if normal movement/speed resumes within the window, offering a +1 minute timer extension, escalating to an automatic emergency alert on timeout, and providing an immediate Manual SOS trigger. Also emits live GPS/speed telemetry and trip start/end summaries for Journey History and Map live-location display.

### Dependencies
Integrates at merge with Part 1 (driver/vehicle context & Journey History recording) and Part 3 (dispatches emergency SOS payload to Firebase).

### Files & Folders
Inside `workspace/part-2/`:
- `app/src/main/java/com/evati/part2/service/` (`JourneyMonitoringService.kt`, `LocationUpdatesManager.kt`, `NotificationHelper.kt`)
- `app/src/main/java/com/evati/part2/detection/` (`SpeedDropDetector.kt`, `CrashDetectionConfig.kt`, `SafetyTimerManager.kt`)
- `app/src/main/java/com/evati/part2/ui/` (`SafetyCheckPromptActivity.kt`, `ManualSosButtonHandler.kt`, `JourneyTelemetryState.kt`)
- `app/src/main/java/com/evati/part2/permissions/` (`LocationPermissionHelper.kt`)
- `AndroidManifest_permissions_snippet.xml` (required Foreground Service & background location permissions/service declarations)
- `README.md` (telemetry callback / StateFlow & SOS payload contract for merge)

### Acceptance Criteria
- Foreground Service runs continuously in the background with a persistent notification when Journey Mode is active and survives app minimization.
- Runtime location (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`) and notification permissions are handled cleanly.
- Sudden speed-drop detection triggers a 30-second interactive countdown notification/prompt.
- Timer auto-cancels if speed recovers to normal, extends by +1 minute on user action, and triggers the SOS callback if unacknowledged after timeout.
- Manual SOS button triggers the emergency alert immediately without waiting for the timer.
- All code is isolated inside `workspace/part-2/`.

### Assigned To
Kaushik

### Timestamps
- **Created:** 2026-12-18T01:28:21+05:30
- **Claimed:** 2026-12-20T00:55:21+05:30
- **Completed:** 2026-12-20T16:33:59+05:30

### Notes
- Follow `.gemini/rules/ai-constraints.md`: write all code strictly inside `workspace/part-2/`.
- Rebuilt standalone Android module (`com.evati.part2`) from repo specs with pure Kotlin detection/timer/contract/permission logic, Android service & Compose UI glue, manifest permissions snippet, `README.md`, `ASSUMPTIONS.md`, and 4 JUnit 4 test suites.
- Verified with JDK 17.0.21.1, Gradle 8.9 wrapper, and Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`) after fixing 5 defects (Kotlin plugin id, `MONITORING` guard, refuse stop during countdown, `canUseFullScreenIntent()` on API 34+, and runtime permission request / `POST_NOTIFICATIONS` guard on API 33+): `:app:testDebugUnitTest` passed 23/23 (0 failures, 0 errors), `:app:assembleDebug` passed, `:app:lintDebug` passed with 0 errors and 28 warnings.
