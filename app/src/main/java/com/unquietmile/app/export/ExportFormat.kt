package com.unquietmile.app.export

import kotlinx.serialization.Serializable

const val EXPORT_FORMAT = "unquiet-mile-locations"
const val EXPORT_FORMAT_VERSION = 1

@Serializable
data class ExportManifest(
    val format: String = EXPORT_FORMAT,
    val formatVersion: Int = EXPORT_FORMAT_VERSION,
    val description: String = "Real-world locations collected with The Unquiet Mile's Location Creator, for use as settings in a location-based mystery game. See README.md.",
    val exportedAt: String = "",
    val appVersion: String = "",
    val region: String = "Sebastopol, California, USA",
    val conventions: Conventions = Conventions(),
    val privateLocationsIncluded: Boolean = false,
    val photosResized: Boolean = false,
    val locationCount: Int = 0,
    val photoCount: Int = 0,
    val locations: List<LocationDto> = emptyList(),
)

@Serializable
data class Conventions(
    val coordinates: String = "WGS84 decimal degrees",
    val distances: String = "metres",
    val gpsAccuracyM: String = "Estimated horizontal error radius (68% confidence) when the point was recorded",
    val arrivalRadiusM: String = "How close the player must be for the game to count them as having arrived",
    val cameraHeadingDeg: String = "Compass direction the phone's back camera was facing, degrees clockwise from true north (0 = N, 90 = E)",
    val cameraElevationDeg: String = "Camera tilt: positive = pointing above the horizon, negative = below",
    val rollDeg: String = "Phone rotation around the camera axis: 0 = upright portrait, about 90 or -90 = landscape",
    val featureMarkers: String = "Points of interest inside a photo. x and y run from 0 to 1 across the upright image, measured from the top-left corner",
    val timestamps: String = "ISO-8601, UTC",
    val photoKinds: String = "'reference' = real photograph, 'victorian' = transformed artwork",
)

@Serializable
data class LocationDto(
    val id: String,
    val folder: String? = null,
    val realName: String = "",
    val fictionalName: String = "",
    val category: String = "Other",
    val tags: List<String> = emptyList(),
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeM: Double? = null,
    val gpsAccuracyM: Float? = null,
    val arrivalRadiusM: Int = 25,
    val cameraHeadingDeg: Float? = null,
    val cameraHeadingCompass: String? = null,
    val cameraElevationDeg: Float? = null,
    val observations: String = "",
    val suggestedCluePlacement: String = "",
    val safePublicViewingArea: String = "",
    val safetyNotes: String = "",
    val isPrivate: Boolean = false,
    val visitCount: Int = 1,
    val lastVisitedAt: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val mapLink: String? = null,
    val photos: List<PhotoDto> = emptyList(),
    val voiceNotes: List<VoiceNoteDto> = emptyList(),
)

@Serializable
data class PhotoDto(
    val id: String,
    val file: String? = null,
    val kind: String = "reference",
    val caption: String = "",
    val takenAt: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val gpsAccuracyM: Float? = null,
    val cameraHeadingDeg: Float? = null,
    val cameraHeadingCompass: String? = null,
    val cameraElevationDeg: Float? = null,
    val rollDeg: Float? = null,
    val featureMarkers: List<MarkerDto> = emptyList(),
)

@Serializable
data class MarkerDto(
    val label: String,
    val note: String = "",
    val x: Float,
    val y: Float,
    val id: String? = null,
)

@Serializable
data class VoiceNoteDto(
    val id: String,
    val file: String? = null,
    val recordedAt: String? = null,
    val durationSec: Double = 0.0,
    val caption: String = "",
)
