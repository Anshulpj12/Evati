# Part 2 Assumptions & Integration Notes

1. **Isolated contract mirrors**: Part 1 models/interfaces and Part 3 `EmergencyDispatchRequest`/`TriggerSource` are mirrored inside `com.evati.part2.contract` so Part 2 builds standalone without modifying `workspace/part-1` or `workspace/part-3`. During final app merge, replace imports with the canonical Part 1 and Part 3 packages.
2. **Speed drop thresholds**:
   - Minimum recent cruising baseline: 35 km/h within a 10 s rolling window.
   - Sudden drop criteria: ≥ 60% drop AND ≥ 30 km/h absolute drop, landing at ≤ 15 km/h.
   - Confirmation requires 2 consecutive low-speed fixes with accuracy ≤ 25 m.
   - Cooldown after a confirmed detection: 60 s.
   - Recovery auto-cancel: accurate fix (≤ 25 m) at ≥ 25 km/h.
3. **Safety timer**:
   - Initial countdown: 30 s.
   - User extension: +60 s per tap, maximum 3 extensions.
   - At most one SOS per `journeyId` (both auto and manual paths share the same guard). Starting a new `journeyId` via `beginJourney` resets the guard.
   - Restart recovery: resume if `now < deadline`; send `AUTO_TIMER_EXPIRED` if `0 <= now - deadline <= 120 s` and no SOS was sent yet; mark `EXPIRED` and send nothing if overdue by more than 120 s.
4. **Permissions & alarms**:
   - `LocationPermissionHelper` requests foreground location first, then background location (API 29+), then `POST_NOTIFICATIONS` (API 33+).
   - `SafetyTimerAlarmScheduler` uses `setExactAndAllowWhileIdle` when allowed and falls back to `setAndAllowWhileIdle` otherwise.
5. **Firebase / secrets**: No `google-services.json`, keystores, or API keys are committed.
6. **Build verification note**: The Gradle wrapper and Android SDK/JDK 17 build were not executed in this environment because only JRE 1.8 is installed locally (no JDK 17, Gradle, `kotlinc`, or Android SDK). Run `:app:testDebugUnitTest` on a machine with JDK 17 and Android SDK 35.
