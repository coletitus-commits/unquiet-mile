package com.unquietmile.app.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.sqrt

data class PositionFix(
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double?,
    val accuracyM: Float?,
    val samples: Int = 1,
)

/** Streams high-accuracy GPS fixes from Google's fused location provider (free, works offline). */
class LocationTracker(context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    @SuppressLint("MissingPermission")
    fun fixes(intervalMs: Long = 1000): Flow<Location> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { trySend(it) }
            }
        }
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            close(e)
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }
}

/**
 * Averages the last few seconds of fixes, weighting precise ones more heavily.
 * Standing still for 10–20 seconds usually gives a noticeably better point than one fix.
 */
class PositionAverager(private val windowMs: Long = 20_000) {
    private data class Sample(val at: Long, val loc: Location)
    private val samples = ArrayDeque<Sample>()

    fun clear() = samples.clear()

    fun add(location: Location) {
        val now = System.currentTimeMillis()
        samples.addLast(Sample(now, location))
        while (samples.isNotEmpty() && now - samples.first().at > windowMs) samples.removeFirst()
        // If we've clearly moved (> 30 m from the newest fix), drop the older samples.
        val newest = location
        samples.removeAll { it.loc.distanceTo(newest) > 30f }
    }

    fun estimate(): PositionFix? {
        if (samples.isEmpty()) return null
        val best = samples.minOf { acc(it.loc) }
        val usable = samples.filter { acc(it.loc) <= best * 1.5f + 1f }
        var wSum = 0.0; var lat = 0.0; var lon = 0.0; var alt = 0.0; var altW = 0.0
        for (s in usable) {
            val a = acc(s.loc).toDouble().coerceAtLeast(1.0)
            val w = 1.0 / (a * a)
            wSum += w
            lat += s.loc.latitude * w
            lon += s.loc.longitude * w
            if (s.loc.hasAltitude()) { alt += s.loc.altitude * w; altW += w }
        }
        // Averaging n independent fixes shrinks the error roughly by sqrt(n), but GPS errors are
        // correlated over short periods, so only claim a modest improvement.
        val improved = (best / sqrt(usable.size.coerceAtMost(4).toFloat()))
        return PositionFix(
            latitude = lat / wSum,
            longitude = lon / wSum,
            altitudeM = if (altW > 0) alt / altW else null,
            accuracyM = improved,
            samples = usable.size,
        )
    }

    private fun acc(l: Location): Float = if (l.hasAccuracy()) l.accuracy else 50f
}
