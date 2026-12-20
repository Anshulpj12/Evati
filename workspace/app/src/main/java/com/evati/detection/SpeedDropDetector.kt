package com.evati.detection

import kotlin.math.max

/**
 * Pure Kotlin representation of a GPS fix. No Android imports.
 */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val speedMps: Double,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val bearingDegrees: Float = 0f,
) {
    val speedKmh: Double get() = speedMps * 3.6
}

/**
 * Result produced by [SpeedDropDetector.onLocationFix].
 */
sealed class DetectionResult {
    data class Ignored(val reason: String) : DetectionResult()
    data object Normal : DetectionResult()
    data class Cooldown(val remainingMs: Long) : DetectionResult()
    data class CandidateDrop(
        val consecutiveLowSpeedCount: Int,
        val requiredCount: Int,
        val baselineSpeedKmh: Double,
        val currentSpeedKmh: Double,
    ) : DetectionResult()

    data class CrashDetected(
        val speedBeforeDropKmh: Double,
        val speedAfterDropKmh: Double,
        val latitude: Double,
        val longitude: Double,
        val timestampMs: Long,
    ) : DetectionResult()
}

/**
 * Detects sudden, severe speed drops consistent with a vehicle collision.
 *
 * Rules:
 * - Fixes with accuracy above [CrashDetectionConfig.maxAccuracyMeters] (25 m) are ignored.
 * - A drop is confirmed only after [CrashDetectionConfig.requiredConsecutiveLowSpeedFixes] (2)
 *   consecutive low-speed fixes following a recent cruising baseline within
 *   [CrashDetectionConfig.detectionWindowMs].
 * - Gradual deceleration naturally lowers the rolling baseline window before speed reaches the
 *   low-speed threshold, avoiding false positives.
 * - A single noisy low-speed spike resets cleanly when normal speed resumes.
 * - Enforces a cooldown window after each confirmed detection.
 */
class SpeedDropDetector(
    private val config: CrashDetectionConfig = CrashDetectionConfig(),
) {
    private data class SpeedSample(val speedKmh: Double, val timestampMs: Long)

    private val recentSamples = ArrayDeque<SpeedSample>()
    private var lastAcceptedTimestampMs: Long? = null
    private var consecutiveLowSpeedFixes: Int = 0
    private var pendingBaselineSpeedKmh: Double? = null
    private var lastTriggeredAtMs: Long? = null

    fun onLocationFix(fix: LocationFix): DetectionResult {
        if (fix.accuracyMeters.isNaN() || fix.accuracyMeters < 0f) {
            return DetectionResult.Ignored("invalid_accuracy")
        }
        if (fix.accuracyMeters > config.maxAccuracyMeters) {
            return DetectionResult.Ignored("accuracy_above_${config.maxAccuracyMeters}m")
        }
        if (fix.speedMps.isNaN() || fix.speedMps.isInfinite() || fix.speedMps < 0.0) {
            return DetectionResult.Ignored("invalid_speed")
        }
        val prevTs = lastAcceptedTimestampMs
        if (prevTs != null && fix.timestampMs < prevTs) {
            return DetectionResult.Ignored("out_of_order_timestamp")
        }

        lastAcceptedTimestampMs = fix.timestampMs
        val currentSpeedKmh = fix.speedKmh

        // Enforce cooldown after a confirmed detection.
        val lastTrigger = lastTriggeredAtMs
        if (lastTrigger != null) {
            val elapsed = fix.timestampMs - lastTrigger
            if (elapsed < config.cooldownMs) {
                pruneWindow(fix.timestampMs)
                recentSamples.addLast(SpeedSample(currentSpeedKmh, fix.timestampMs))
                consecutiveLowSpeedFixes = 0
                pendingBaselineSpeedKmh = null
                return DetectionResult.Cooldown(remainingMs = config.cooldownMs - elapsed)
            }
        }

        pruneWindow(fix.timestampMs)

        // When a candidate drop is already in progress, keep its original baseline so a second
        // consecutive low-speed fix confirms the drop even if the rolling window slides slightly.
        val windowBaseline = recentSamples.maxOfOrNull { it.speedKmh } ?: 0.0
        val effectiveBaseline = pendingBaselineSpeedKmh ?: windowBaseline

        val isLowSpeed = currentSpeedKmh <= config.lowSpeedThresholdKmh
        val dropAmount = max(0.0, effectiveBaseline - currentSpeedKmh)
        val dropRatio = if (effectiveBaseline > 0.0) dropAmount / effectiveBaseline else 0.0
        val meetsDropCriteria = effectiveBaseline >= config.minCruiseSpeedKmh &&
            dropAmount >= config.minAbsoluteDropKmh &&
            dropRatio >= config.speedDropRatioThreshold

        recentSamples.addLast(SpeedSample(currentSpeedKmh, fix.timestampMs))

        if (isLowSpeed && meetsDropCriteria) {
            if (pendingBaselineSpeedKmh == null) {
                pendingBaselineSpeedKmh = effectiveBaseline
            }
            consecutiveLowSpeedFixes += 1
            if (consecutiveLowSpeedFixes >= config.requiredConsecutiveLowSpeedFixes) {
                val confirmedBaseline = pendingBaselineSpeedKmh ?: effectiveBaseline
                lastTriggeredAtMs = fix.timestampMs
                consecutiveLowSpeedFixes = 0
                pendingBaselineSpeedKmh = null
                recentSamples.clear()
                return DetectionResult.CrashDetected(
                    speedBeforeDropKmh = confirmedBaseline,
                    speedAfterDropKmh = currentSpeedKmh,
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    timestampMs = fix.timestampMs,
                )
            }
            return DetectionResult.CandidateDrop(
                consecutiveLowSpeedCount = consecutiveLowSpeedFixes,
                requiredCount = config.requiredConsecutiveLowSpeedFixes,
                baselineSpeedKmh = pendingBaselineSpeedKmh ?: effectiveBaseline,
                currentSpeedKmh = currentSpeedKmh,
            )
        }

        // Speed recovered or did not meet sudden-drop criteria: clear pending candidate.
        consecutiveLowSpeedFixes = 0
        pendingBaselineSpeedKmh = null
        return DetectionResult.Normal
    }

    /**
     * Returns true if [fix] is accurate enough and fast enough to count as normal driving recovery.
     */
    fun isRecoveryFix(fix: LocationFix): Boolean {
        if (fix.accuracyMeters.isNaN() || fix.accuracyMeters < 0f) return false
        if (fix.accuracyMeters > config.maxAccuracyMeters) return false
        if (fix.speedMps.isNaN() || fix.speedMps.isInfinite() || fix.speedMps < 0.0) return false
        return fix.speedKmh >= config.recoverySpeedKmh
    }

    fun reset() {
        recentSamples.clear()
        lastAcceptedTimestampMs = null
        consecutiveLowSpeedFixes = 0
        pendingBaselineSpeedKmh = null
        lastTriggeredAtMs = null
    }

    private fun pruneWindow(nowMs: Long) {
        val cutoff = nowMs - config.detectionWindowMs
        while (recentSamples.isNotEmpty() && recentSamples.first().timestampMs < cutoff) {
            recentSamples.removeFirst()
        }
    }
}
