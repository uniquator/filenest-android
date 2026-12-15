package me.uq.filenest

import org.junit.Assert.*
import org.junit.Test

class CompassUtilsTest {

    @Test
    fun testComputeShortestAngleDiff() {
        // Simple forward difference
        val diff1 = CompassFilter.computeShortestAngleDiff(10f, 0f)
        assertEquals(10f, diff1, 0.001f)

        // Simple backward difference
        val diff2 = CompassFilter.computeShortestAngleDiff(350f, 0f)
        assertEquals(-10f, diff2, 0.001f)

        // Wraparound forward: from 355° to 5°
        val diff3 = CompassFilter.computeShortestAngleDiff(5f, 355f)
        assertEquals(10f, diff3, 0.001f)

        // Wraparound backward: from 5° to 355°
        val diff4 = CompassFilter.computeShortestAngleDiff(355f, 5f)
        assertEquals(-10f, diff4, 0.001f)
    }

    @Test
    fun testCompassFilterSmoothingAndDeadband() {
        val filter = CompassFilter(alpha = 0.5f, thresholdDegrees = 1.0f)
        
        // Initial reading
        val val1 = filter.update(0f)
        assertEquals(0f, val1, 0.001f)

        // Reading within deadband threshold (< 1.0°)
        val val2 = filter.update(0.5f)
        assertEquals(0f, val2, 0.001f)

        // Reading above threshold (10.0°) -> alpha 0.5 -> should move 5°
        val val3 = filter.update(10f)
        assertEquals(5f, val3, 0.001f)
    }

    @Test
    fun testDirectionLabel() {
        assertEquals("North", CompassFilter.getDirectionLabel(0f))
        assertEquals("North", CompassFilter.getDirectionLabel(355f))
        assertEquals("East", CompassFilter.getDirectionLabel(90f))
        assertEquals("South", CompassFilter.getDirectionLabel(180f))
        assertEquals("West", CompassFilter.getDirectionLabel(270f))
        assertEquals("North-East", CompassFilter.getDirectionLabel(45f))
    }

    @Test
    fun testMotionDetectorStationary() {
        val detector = MotionDetector(windowSize = 10)
        repeat(10) {
            detector.onAccelerometerEvent(0f, 0f, 9.81f)
        }
        val (state, speed) = detector.evaluateMotionState(gpsSpeedMps = 0f, gpsHasSpeed = true)
        assertEquals(MotionState.STATIONARY, state)
        assertEquals(0f, speed, 0.001f)
    }

    @Test
    fun testMotionDetectorWalkingWithSteps() {
        val detector = MotionDetector(windowSize = 10)
        detector.onStepDetected(System.currentTimeMillis())
        val (state, _) = detector.evaluateMotionState(gpsSpeedMps = 1.0f, gpsHasSpeed = true)
        assertEquals(MotionState.WALKING, state)
    }

    @Test
    fun testMotionDetectorInVehicle() {
        val detector = MotionDetector(windowSize = 10)
        val (state, speed) = detector.evaluateMotionState(gpsSpeedMps = 10.0f, gpsHasSpeed = true) // 36 km/h
        assertEquals(MotionState.IN_VEHICLE, state)
        assertEquals(36f, speed, 0.001f)
    }

    @Test
    fun testTrueNorthAzimuth() {
        val trueNorth = GeomagneticHelper.getTrueNorthAzimuth(350f, 15f)
        assertEquals(5f, trueNorth, 0.001f)
    }
}
