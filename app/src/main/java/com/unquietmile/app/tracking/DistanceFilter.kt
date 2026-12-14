package com.unquietmile.app.tracking

import kotlin.math.max

/** A GPS reading, free of Android types so the filter can be unit-tested. */
data class Fix(val timeMs: Long, val lat: Double, val lon: Double, val accuracyM: Float)

enum class FixVerdict { ANCHOR, COUNTED, TOO_SMALL, INACCURATE, TOO_FAST, NO_STEPS }

data class FixResult(val verdict: FixVerdict, val addedM: Double = 0.0, val rejectedM: Double = 0.0)

/**
 * Turns noisy GPS into distance walked.
 *
 * - Fixes worse than [maxAccuracyM] are ignored.
 * - Movement smaller than the combined GPS error is held back until it adds up, so standing still
 *   doesn't accumulate "drift" distance.
 * - Movement faster than [maxFootSpeedMps] (about 14 mph) is treated as a vehicle and not counted.
 * - If the phone has a step counter, movement with no steps in the last [stepWindowMs] is not counted
 *   (slow traffic, buses, someone else driving).
 * Speed never affects how much a counted distance is worth.
 */
class DistanceFilter(
    private val maxAccuracyM: Float = 25f,
    private val maxFootSpeedMps: Double = 6.3,
    private val stepWindowMs: Long = 20_000,
    private val minMoveM: Double = 5.0,
) {
    private var anchor: Fix? = null
    private var lastStepAt: Long? = null
    var hasStepSensor: Boolean = false

    fun reset() {
        anchor = null
    }

    fun onSteps(timeMs: Long, newSteps: Long) {
        if (newSteps > 0) lastStepAt = timeMs
    }

    fun onFix(fix: Fix): FixResult {
        if (fix.accuracyM > maxAccuracyM) return FixResult(FixVerdict.INACCURATE)
        val a = anchor
        if (a == null) {
            anchor = fix
            return FixResult(FixVerdict.ANCHOR)
        }
        val d = haversineM(a.lat, a.lon, fix.lat, fix.lon)
        val dt = (fix.timeMs - a.timeMs) / 1000.0
        if (dt <= 0) return FixResult(FixVerdict.TOO_SMALL)

        val threshold = max(minMoveM, 0.5 * (a.accuracyM + fix.accuracyM))
        if (d < threshold) return FixResult(FixVerdict.TOO_SMALL)

        if (d / dt > maxFootSpeedMps) {
            anchor = fix
            return FixResult(FixVerdict.TOO_FAST, rejectedM = d)
        }
        val stepAt = lastStepAt
        if (hasStepSensor && (stepAt == null || fix.timeMs - stepAt > stepWindowMs)) {
            anchor = fix
            return FixResult(FixVerdict.NO_STEPS, rejectedM = d)
        }
        anchor = fix
        return FixResult(FixVerdict.COUNTED, addedM = d)
    }

    companion object {
        fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_008.8
            val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
            val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
            val h = Math.sin(dp / 2).let { it * it } + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2).let { it * it }
            return 2 * r * Math.asin(Math.sqrt(h.coerceIn(0.0, 1.0)))
        }
    }
}
