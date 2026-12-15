package me.uq.filenest

import android.hardware.GeomagneticField
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Utility for low-pass filtering azimuth angles with 360-degree wraparound.
 */
class CompassFilter(
    private val alpha: Float = 0.15f,
    private val thresholdDegrees: Float = 0.15f
) {
    private var smoothedAzimuth: Float? = null

    fun update(rawAzimuth: Float): Float {
        val normalizedRaw = (rawAzimuth % 360f + 360f) % 360f
        val current = smoothedAzimuth ?: run {
            smoothedAzimuth = normalizedRaw
            return normalizedRaw
        }

        val diff = computeShortestAngleDiff(normalizedRaw, current)
        if (abs(diff) >= thresholdDegrees) {
            val next = (current + alpha * diff + 360f) % 360f
            smoothedAzimuth = next
        }
        return smoothedAzimuth!!
    }

    fun getCurrent(): Float = smoothedAzimuth ?: 0f

    fun reset() {
        smoothedAzimuth = null
    }

    companion object {
        fun computeShortestAngleDiff(target: Float, current: Float): Float {
            var diff = (target - current) % 360f
            if (diff > 180f) diff -= 360f
            if (diff < -180f) diff += 360f
            return diff
        }

        fun getDirectionLabel(azimuthDegrees: Float): String {
            val normalized = (azimuthDegrees.roundToNearestInt() % 360 + 360) % 360
            return when (normalized) {
                in 338..360, in 0..22 -> "North"
                in 23..67 -> "North-East"
                in 68..112 -> "East"
                in 113..157 -> "South-East"
                in 158..202 -> "South"
                in 203..247 -> "South-West"
                in 248..292 -> "West"
                in 293..337 -> "North-West"
                else -> "North"
            }
        }

        private fun Float.roundToNearestInt(): Int {
            return kotlin.math.round(this).toInt()
        }
    }
}

/**
 * User physical motion states based on sensors and GPS.
 */
enum class MotionState(val label: String, val icon: String) {
    STATIONARY("Stationary", "🧍"),
    WALKING("Walking", "🚶"),
    RUNNING("Running", "🏃"),
    IN_VEHICLE("In Vehicle", "🚗")
}

/**
 * Movement detector processing accelerometer, step detector, and GPS speed data.
 */
class MotionDetector(private val windowSize: Int = 20) {
    private val accelWindow = FloatArray(windowSize)
    private var windowIndex = 0
    private var windowCount = 0

    private var lastStepTimeMs: Long = 0L

    fun onAccelerometerEvent(x: Float, y: Float, z: Float) {
        val magnitude = sqrt(x * x + y * y + z * z) - 9.81f
        accelWindow[windowIndex] = magnitude
        windowIndex = (windowIndex + 1) % windowSize
        if (windowCount < windowSize) {
            windowCount++
        }
    }

    fun onStepDetected(timestampMs: Long = System.currentTimeMillis()) {
        lastStepTimeMs = timestampMs
    }

    fun getVariance(): Float {
        if (windowCount == 0) return 0f
        var sum = 0f
        for (i in 0 until windowCount) {
            sum += accelWindow[i]
        }
        val mean = sum / windowCount
        var varSum = 0f
        for (i in 0 until windowCount) {
            val diff = accelWindow[i] - mean
            varSum += diff * diff
        }
        return varSum / windowCount
    }

    fun evaluateMotionState(
        gpsSpeedMps: Float?,
        gpsHasSpeed: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<MotionState, Float> {
        val speedKmh = if (gpsHasSpeed && gpsSpeedMps != null && gpsSpeedMps >= 0) gpsSpeedMps * 3.6f else 0f

        if (speedKmh >= 18f) {
            return MotionState.IN_VEHICLE to speedKmh
        }

        val variance = getVariance()
        val isRecentStep = (nowMs - lastStepTimeMs) < 3000L

        val state = when {
            speedKmh >= 7f || (isRecentStep && variance > 3.0f) -> MotionState.RUNNING
            speedKmh >= 1.5f || isRecentStep || variance > 0.25f -> MotionState.WALKING
            else -> MotionState.STATIONARY
        }

        return state to speedKmh
    }

    fun reset() {
        windowIndex = 0
        windowCount = 0
        lastStepTimeMs = 0L
    }
}

/**
 * Magnetic declination and True North helper.
 */
object GeomagneticHelper {
    fun getDeclination(latitude: Double, longitude: Double, altitude: Double, timeMs: Long = System.currentTimeMillis()): Float {
        return try {
            val geoField = GeomagneticField(
                latitude.toFloat(),
                longitude.toFloat(),
                altitude.toFloat(),
                timeMs
            )
            geoField.declination
        } catch (e: Exception) {
            0f
        }
    }

    fun getTrueNorthAzimuth(magneticAzimuth: Float, declination: Float): Float {
        return (magneticAzimuth + declination + 360f) % 360f
    }
}
