package com.unquietmile.app.lab

import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.data.SurveyPhoto
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.sensors.OrientationTracker

/** A compass direction and tilt that a placeholder is pinned to. */
data class Anchor(val label: String, val headingDeg: Float, val elevationDeg: Float, val fromMarker: Boolean = false)

object Anchors {
    /** Approximate field of view of a full portrait photo from the main camera (Pixel 7 Pro: about 52° x 69°). */
    const val H_FOV = 52f
    const val V_FOV = 69f
    /** The live preview fills the screen height with the camera's long side, so degrees per pixel = height / this. */
    const val SCREEN_V_FOV = 69f

    fun angleDiff(a: Float, b: Float): Float = ((a - b + 540f) % 360f) - 180f

    /** The place's own direction, plus one anchor per feature marker on its reference photos. */
    fun forLocation(loc: SurveyLocation?, photos: List<SurveyPhoto>, defaultElevation: Float): List<Anchor> {
        val list = mutableListOf<Anchor>()
        loc?.headingDeg?.let { list += Anchor("Where the place was photographed", it, defaultElevation) }
        for (p in photos.filter { it.kind == PhotoKinds.REFERENCE }) {
            val h = p.headingDeg ?: continue
            for (m in SurveyRepository.decodeMarkers(p.markersJson)) {
                list += Anchor(
                    "Marker: ${m.label}",
                    OrientationTracker.normalize(h + (m.x - 0.5f) * H_FOV),
                    (p.elevationDeg ?: 0f) - (m.y - 0.5f) * V_FOV,
                    fromMarker = true,
                )
            }
        }
        return list
    }
}
