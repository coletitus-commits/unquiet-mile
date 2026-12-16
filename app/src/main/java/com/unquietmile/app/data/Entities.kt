package com.unquietmile.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** A real-world place registered with the Location Creator. */
@Entity(tableName = "locations")
data class SurveyLocation(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    val realName: String = "",
    val fictionalName: String = "",
    val category: String = Categories.OTHER,
    val tags: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeM: Double? = null,
    val accuracyM: Float? = null,
    /** Direction the back camera faced when registered, degrees from true north. */
    val headingDeg: Float? = null,
    /** Camera tilt above (+) or below (-) the horizon, degrees. */
    val elevationDeg: Float? = null,
    val arrivalRadiusM: Int = 25,
    val observations: String = "",
    val cluePlacement: String = "",
    val safeViewingArea: String = "",
    val safetyNotes: String = "",
    val isPrivate: Boolean = false,
    val visitCount: Int = 1,
    val lastVisitedAt: Long? = null,
)

@Entity(
    tableName = "photos",
    foreignKeys = [ForeignKey(
        entity = SurveyLocation::class,
        parentColumns = ["id"],
        childColumns = ["locationId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("locationId")],
)
data class SurveyPhoto(
    @PrimaryKey val id: String,
    val locationId: String,
    /** Path relative to the app's media folder. */
    val fileName: String,
    val takenAt: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyM: Float? = null,
    val headingDeg: Float? = null,
    val elevationDeg: Float? = null,
    val rollDeg: Float? = null,
    val caption: String = "",
    /** "reference" for real photos, "victorian" for transformed artwork. */
    val kind: String = PhotoKinds.REFERENCE,
    /** JSON list of [FeatureMarker]. */
    val markersJson: String = "[]",
)

@Entity(
    tableName = "voice_notes",
    foreignKeys = [ForeignKey(
        entity = SurveyLocation::class,
        parentColumns = ["id"],
        childColumns = ["locationId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("locationId")],
)
data class VoiceNote(
    @PrimaryKey val id: String,
    val locationId: String,
    val fileName: String,
    val recordedAt: Long,
    val durationMs: Long,
    val caption: String = "",
)

/** A point of interest inside a photo, in 0..1 coordinates of the upright image. */
@Serializable
data class FeatureMarker(
    val id: String,
    val x: Float,
    val y: Float,
    val label: String,
    val note: String = "",
)

object PhotoKinds {
    const val REFERENCE = "reference"
    const val VICTORIAN = "victorian"
}

object Categories {
    const val HOME = "Home / headquarters"
    const val OTHER = "Other"
    val all = listOf(
        "Residence",
        "Downtown",
        "Shop",
        "Restaurant / café",
        "Park",
        "Trail",
        "Bridge",
        "Landmark",
        "Sculpture / art",
        "Community building",
        "Church",
        "Natural feature",
        HOME,
        OTHER,
    )
}

object FeatureLabels {
    val suggestions = listOf("Head", "Window", "Doorway", "Rooftop", "Bench", "Sign", "Wall", "Tree", "Statue", "Ground", "Other")
}
