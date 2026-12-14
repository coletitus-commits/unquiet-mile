package com.unquietmile.app.story

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Approximate sunrise/sunset test (NOAA formula, good to a few minutes). */
object Daylight {
    fun isDaylight(lat: Double, lon: Double, timeMs: Long): Boolean {
        val t = Instant.ofEpochMilli(timeMs).atOffset(ZoneOffset.UTC)
        val dayOfYear = t.dayOfYear
        val hour = t.hour + t.minute / 60.0
        val g = 2 * Math.PI / 365 * (dayOfYear - 1 + (hour - 12) / 24)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) +
            0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val latR = Math.toRadians(lat)
        val cosHa = cos(Math.toRadians(90.833)) / (cos(latR) * cos(decl)) - tan(latR) * tan(decl)
        if (cosHa <= -1) return true
        if (cosHa >= 1) return false
        val ha = Math.toDegrees(acos(cosHa))
        val sunriseMin = 720 - 4 * (lon + ha) - eqTime
        val sunsetMin = 720 - 4 * (lon - ha) - eqTime
        val nowMin = hour * 60
        // Handle wrap-around past midnight UTC.
        fun within(x: Double) = x in sunriseMin..sunsetMin
        return within(nowMin) || within(nowMin + 1440) || within(nowMin - 1440)
    }
}
