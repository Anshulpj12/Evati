package com.evati.part2.detection

/**
 * Pure configuration for crash detection and the safety confirmation timer.
 * Contains no Android imports.
 */
data class CrashDetectionConfig(
    /** Minimum recent cruising speed (km/h) required before a drop is considered crash-worthy. */
    val minCruiseSpeedKmh: Double = 35.0,
    /** Minimum fractional speed drop relative to the recent baseline (0.60 = 60% drop). */
    val speedDropRatioThreshold: Double = 0.60,
    /** Minimum absolute drop in km/h relative to the recent baseline. */
    val minAbsoluteDropKmh: Double = 30.0,
    /** Post-drop speed threshold (km/h) treated as a stopped/low-speed fix. */
    val lowSpeedThresholdKmh: Double = 15.0,
    /** Number of consecutive low-speed fixes needed to confirm a sudden speed drop. */
    val requiredConsecutiveLowSpeedFixes: Int = 2,
    /** Fixes with GPS accuracy worse (greater) than this value in meters are ignored. */
    val maxAccuracyMeters: Float = 25.0f,
    /** Lookback window (ms) for cruising baseline; distinguishes sudden drops from gradual braking. */
    val detectionWindowMs: Long = 10_000L,
    /** Cooldown (ms) after a confirmed drop during which new detections are suppressed. */
    val cooldownMs: Long = 60_000L,
    /** Speed (km/h) at or above which the driver is considered recovered and the timer auto-cancels. */
    val recoverySpeedKmh: Double = 25.0,
    /** Initial safety check countdown duration (30 seconds). */
    val countdownDurationMs: Long = 30_000L,
    /** Duration added on each user timer extension (+60 seconds). */
    val extensionDurationMs: Long = 60_000L,
    /** Maximum number of +60 s extensions allowed during a single countdown. */
    val maxExtensions: Int = 3,
    /** Grace window (ms) after a missed deadline during which a restarted service still sends SOS. */
    val restartGraceWindowMs: Long = 120_000L
)
