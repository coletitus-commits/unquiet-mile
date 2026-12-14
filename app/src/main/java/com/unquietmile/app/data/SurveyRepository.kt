package com.unquietmile.app.data

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import com.unquietmile.app.sensors.OrientationReading
import com.unquietmile.app.sensors.PositionFix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class SurveyRepository(private val context: Context, val dao: SurveyDao) {

    /** For saves that must finish even if the screen that started them goes away. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val mediaDir: File = File(context.filesDir, "media").apply { mkdirs() }

    fun mediaFile(relativePath: String): File = File(mediaDir, relativePath)

    fun prepareMediaFile(relativePath: String): File =
        mediaFile(relativePath).also { it.parentFile?.mkdirs() }

    fun photoPath(photoId: String, extension: String = "jpg") = "photos/$photoId.$extension"
    fun audioPath(noteId: String) = "audio/$noteId.m4a"

    val locations = dao.observeLocations()
    val allPhotos = dao.observeAllPhotos()
    fun location(id: String) = dao.observeLocation(id)
    fun photos(locationId: String) = dao.observePhotos(locationId)
    fun photo(id: String) = dao.observePhoto(id)
    fun voiceNotes(locationId: String) = dao.observeVoiceNotes(locationId)

    suspend fun createLocation(fix: PositionFix?, orientation: OrientationReading?): String {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val name = "Untitled " + SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(now))
        dao.upsertLocation(
            SurveyLocation(
                id = id,
                createdAt = now,
                updatedAt = now,
                realName = name,
                latitude = fix?.latitude,
                longitude = fix?.longitude,
                altitudeM = fix?.altitudeM,
                accuracyM = fix?.accuracyM,
                headingDeg = orientation?.cameraHeadingDeg,
                elevationDeg = orientation?.cameraElevationDeg,
                lastVisitedAt = now,
            )
        )
        return id
    }

    suspend fun updateLocation(location: SurveyLocation) {
        dao.upsertLocation(location.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteLocation(id: String) = withContext(Dispatchers.IO) {
        dao.photosFor(id).forEach { mediaFile(it.fileName).delete() }
        dao.voiceNotesFor(id).forEach { mediaFile(it.fileName).delete() }
        dao.deleteLocation(id)
    }

    suspend fun addPhoto(photo: SurveyPhoto) {
        dao.upsertPhoto(photo)
        touch(photo.locationId)
    }

    suspend fun updatePhoto(photo: SurveyPhoto) = dao.upsertPhoto(photo)

    suspend fun deletePhoto(photo: SurveyPhoto) = withContext(Dispatchers.IO) {
        mediaFile(photo.fileName).delete()
        dao.deletePhoto(photo)
    }

    suspend fun addVoiceNote(note: VoiceNote) {
        dao.upsertVoiceNote(note)
        touch(note.locationId)
    }

    suspend fun deleteVoiceNote(note: VoiceNote) = withContext(Dispatchers.IO) {
        mediaFile(note.fileName).delete()
        dao.deleteVoiceNote(note)
    }

    /** Copies an image chosen from the gallery into the app and attaches it to a location. */
    suspend fun importImage(locationId: String, uri: Uri, kind: String) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val ext = resolver.getType(uri)
            ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "jpg"
        val id = UUID.randomUUID().toString()
        val rel = photoPath(id, ext)
        resolver.openInputStream(uri)?.use { input ->
            prepareMediaFile(rel).outputStream().use { input.copyTo(it) }
        } ?: return@withContext
        addPhoto(
            SurveyPhoto(
                id = id,
                locationId = locationId,
                fileName = rel,
                takenAt = System.currentTimeMillis(),
                kind = kind,
                caption = if (kind == PhotoKinds.VICTORIAN) "Victorian artwork" else "",
            )
        )
    }

    private suspend fun touch(locationId: String) {
        dao.getLocation(locationId)?.let { dao.upsertLocation(it.copy(updatedAt = System.currentTimeMillis())) }
    }

    companion object {
        val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun decodeMarkers(text: String): List<FeatureMarker> =
            runCatching { json.decodeFromString<List<FeatureMarker>>(text) }.getOrDefault(emptyList())

        fun encodeMarkers(markers: List<FeatureMarker>): String =
            Json.encodeToString(markers)
    }
}
