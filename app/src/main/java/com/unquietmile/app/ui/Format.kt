package com.unquietmile.app.ui

import androidx.compose.ui.graphics.Color
import com.unquietmile.app.sensors.OrientationTracker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object Fmt {
    fun coord(v: Double?) = v?.let { "%.6f".format(Locale.US, it) } ?: "—"

    fun accuracy(m: Float?) = m?.let { "±${it.roundToInt()} m" } ?: "no fix"

    fun accuracyColor(m: Float?): Color = when {
        m == null -> Palette.Rust
        m <= 6f -> Palette.Verdigris
        m <= 15f -> Palette.Amber
        else -> Palette.Rust
    }

    fun heading(deg: Float?) = deg?.let { "${it.roundToInt()}° ${OrientationTracker.cardinal(it)}" } ?: "—"

    /** Distance in feet/miles. */
    fun distance(meters: Float?): String {
        meters ?: return ""
        val feet = meters * 3.28084f
        return if (feet < 1000) "${feet.roundToInt()} ft" else "%.2f mi".format(Locale.US, meters / 1609.344f)
    }

    fun miles(m: Double) = "%.2f mi".format(Locale.US, m / 1609.344)

    fun date(ms: Long?) = ms?.let { SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(Date(it)) } ?: "—"

    fun duration(ms: Long): String {
        val s = (ms / 1000).toInt()
        return "%d:%02d".format(s / 60, s % 60)
    }
}
