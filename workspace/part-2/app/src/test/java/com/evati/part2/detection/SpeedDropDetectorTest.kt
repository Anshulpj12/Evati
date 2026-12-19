package com.evati.part2.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedDropDetectorTest {

    private fun fix(
        speedKmh: Double,
        timestampMs: Long,
        accuracyMeters: Float = 8f,
        lat: Double = 28.6139,
        lng: Double = 77.2090
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        speedMps = speedKmh / 3.6,
        accuracyMeters = accuracyMeters,
        timestampMs = timestampMs
    )

    @Test
    fun normalCruise_neverTriggers() {
        val detector = SpeedDropDetector()
        for (i in 0..10) {
            val result = detector.onLocationFix(fix(speedKmh = 80.0 - (i % 3), timestampMs = i * 2_000L))
            assertEquals(DetectionResult.Normal, result)
        }
    }

    @Test
    fun suddenDrop_confirmsOnlyAfterTwoConsecutiveLowSpeedFixes() {
        val detector = SpeedDropDetector()
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(80.0, 0L)))
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(82.0, 2_000L)))

        val firstLow = detector.onLocationFix(fix(10.0, 4_000L))
        assertTrue("Expected CandidateDrop on 1st low-speed fix", firstLow is DetectionResult.CandidateDrop)
        firstLow as DetectionResult.CandidateDrop
        assertEquals(1, firstLow.consecutiveLowSpeedCount)
        assertEquals(2, firstLow.requiredCount)

        val secondLow = detector.onLocationFix(fix(5.0, 6_000L))
        assertTrue("Expected CrashDetected on 2nd consecutive low-speed fix", secondLow is DetectionResult.CrashDetected)
        secondLow as DetectionResult.CrashDetected
        assertEquals(82.0, secondLow.speedBeforeDropKmh, 0.01)
        assertEquals(5.0, secondLow.speedAfterDropKmh, 0.01)
    }

    @Test
    fun gradualSlowdown_doesNotTrigger() {
        val detector = SpeedDropDetector()
        val speeds = listOf(80.0, 68.0, 56.0, 44.0, 32.0, 20.0, 12.0, 5.0, 0.0)
        speeds.forEachIndexed { index, speed ->
            val result = detector.onLocationFix(fix(speedKmh = speed, timestampMs = index * 4_000L))
            assertFalse(
                "Gradual slowdown should not trigger at index=$index speed=$speed",
                result is DetectionResult.CrashDetected
            )
        }
    }

    @Test
    fun singleNoisySpike_resetsAndDoesNotTrigger() {
        val detector = SpeedDropDetector()
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(80.0, 0L)))
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(80.0, 2_000L)))

        val spike = detector.onLocationFix(fix(4.0, 4_000L))
        assertTrue(spike is DetectionResult.CandidateDrop)

        // Speed returns to normal on the very next fix.
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(78.0, 6_000L)))

        // Another single isolated spike still does not trigger.
        val spike2 = detector.onLocationFix(fix(6.0, 8_000L))
        assertTrue(spike2 is DetectionResult.CandidateDrop)
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(75.0, 10_000L)))
    }

    @Test
    fun fixesWithAccuracyAbove25m_areIgnored() {
        val detector = SpeedDropDetector()
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(80.0, 0L, accuracyMeters = 10f)))

        val noisy1 = detector.onLocationFix(fix(0.0, 2_000L, accuracyMeters = 25.1f))
        val noisy2 = detector.onLocationFix(fix(0.0, 4_000L, accuracyMeters = 45.0f))
        assertTrue(noisy1 is DetectionResult.Ignored)
        assertTrue(noisy2 is DetectionResult.Ignored)

        // Exact boundary 25.0 m is accepted.
        val boundary = detector.onLocationFix(fix(80.0, 6_000L, accuracyMeters = 25.0f))
        assertEquals(DetectionResult.Normal, boundary)
    }

    @Test
    fun cooldown_suppressesRepeatedTriggersUntilElapsed() {
        val detector = SpeedDropDetector(CrashDetectionConfig(cooldownMs = 60_000L))
        detector.onLocationFix(fix(80.0, 0L))
        detector.onLocationFix(fix(5.0, 2_000L))
        val firstCrash = detector.onLocationFix(fix(2.0, 4_000L))
        assertTrue(firstCrash is DetectionResult.CrashDetected)

        val duringCooldown = detector.onLocationFix(fix(80.0, 10_000L))
        assertTrue(duringCooldown is DetectionResult.Cooldown)
        assertTrue(detector.onLocationFix(fix(2.0, 12_000L)) is DetectionResult.Cooldown)
        assertTrue(detector.onLocationFix(fix(2.0, 14_000L)) is DetectionResult.Cooldown)

        // After 60 s cooldown from t=4_000ms (i.e. >= 64_000ms), detection works again.
        assertEquals(DetectionResult.Normal, detector.onLocationFix(fix(80.0, 65_000L)))
        assertTrue(detector.onLocationFix(fix(5.0, 67_000L)) is DetectionResult.CandidateDrop)
        assertTrue(detector.onLocationFix(fix(2.0, 69_000L)) is DetectionResult.CrashDetected)
    }

    @Test
    fun recoveryFix_respectsSpeedAndAccuracy() {
        val detector = SpeedDropDetector()
        assertTrue(detector.isRecoveryFix(fix(30.0, 0L, accuracyMeters = 12f)))
        assertFalse(detector.isRecoveryFix(fix(10.0, 0L, accuracyMeters = 12f)))
        assertFalse(detector.isRecoveryFix(fix(50.0, 0L, accuracyMeters = 30f)))
    }
}
