package com.unquietmile.app.lab

import com.unquietmile.app.data.FeatureMarker
import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.data.SurveyPhoto
import com.unquietmile.app.data.SurveyRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class AnchorsTest {
    @Test fun angleDiffWrapsAroundNorth() {
        assertEquals(20f, Anchors.angleDiff(10f, 350f), 0.001f)
        assertEquals(-20f, Anchors.angleDiff(350f, 10f), 0.001f)
        assertEquals(0f, Anchors.angleDiff(90f, 90f), 0.001f)
    }

    @Test fun markersBecomeDirections() {
        val loc = SurveyLocation(id = "a", createdAt = 0, updatedAt = 0, headingDeg = 100f)
        val marker = FeatureMarker("m", x = 1f, y = 0f, label = "Rooftop")
        val photo = SurveyPhoto(
            id = "p", locationId = "a", fileName = "x.jpg", takenAt = 0, headingDeg = 100f, elevationDeg = 0f,
            kind = PhotoKinds.REFERENCE, markersJson = SurveyRepository.encodeMarkers(listOf(marker)),
        )
        val anchors = Anchors.forLocation(loc, listOf(photo), defaultElevation = 18f)
        assertEquals(2, anchors.size)
        assertEquals(18f, anchors[0].elevationDeg, 0.001f)
        // Right edge of the photo: half the horizontal field of view to the right; top edge: half the vertical up.
        assertEquals(100f + Anchors.H_FOV / 2, anchors[1].headingDeg, 0.001f)
        assertEquals(Anchors.V_FOV / 2, anchors[1].elevationDeg, 0.001f)
        assertEquals("Marker: Rooftop", anchors[1].label)
    }

    @Test fun victorianPhotosAreNotAnchors() {
        val photo = SurveyPhoto(
            id = "p", locationId = "a", fileName = "x.jpg", takenAt = 0, headingDeg = 0f, kind = PhotoKinds.VICTORIAN,
            markersJson = SurveyRepository.encodeMarkers(listOf(FeatureMarker("m", 0.5f, 0.5f, "Door"))),
        )
        assertEquals(0, Anchors.forLocation(null, listOf(photo), 0f).size)
    }

    @Test fun everyAvailableExperimentHasAUniqueId() {
        assertEquals(ArExperiments.all.size, ArExperiments.byId.size)
    }
}
