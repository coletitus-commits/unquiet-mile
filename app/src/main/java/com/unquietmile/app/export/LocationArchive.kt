package com.unquietmile.app.export

import android.content.Context
import android.net.Uri
import com.unquietmile.app.BuildConfig
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.ArTestResult
import com.unquietmile.app.data.AudioTriggers
import com.unquietmile.app.lab.ArExperiments
import com.unquietmile.app.data.FeatureMarker
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.data.SurveyPhoto
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.data.VoiceNote
import com.unquietmile.app.media.ImageUtils
import com.unquietmile.app.sensors.OrientationTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ExportOptions(
    val includePrivate: Boolean = false,
    val includeVoiceNotes: Boolean = true,
    val resizePhotos: Boolean = true,
    val maxPhotoDim: Int = 2048,
    /** Export only these locations (null = all). Private ones still need [includePrivate]. */
    val onlyIds: Set<String>? = null,
)

data class ImportResult(val locations: Int, val photos: Int, val voiceNotes: Int, val skippedFiles: Int)

object LocationArchive {

    private fun iso(ms: Long?): String? = ms?.let { Instant.ofEpochMilli(it).toString() }
    private fun parseIso(s: String?): Long? = s?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    private val idPattern = Regex("^[A-Za-z0-9_-]{1,64}$")
    private fun safeId(id: String?): String = if (id != null && idPattern.matches(id)) id else UUID.randomUUID().toString()

    private fun slug(text: String): String =
        text.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "location" }

    suspend fun export(context: Context, repo: SurveyRepository, options: ExportOptions): File =
        withContext(Dispatchers.IO) {
            val dao = repo.dao
            val lab = (context.applicationContext as UnquietApp).database.labDao()
            val cues = lab.allCues()
            val locations = dao.allLocations()
                .filter { options.includePrivate || !it.isPrivate }
                .filter { options.onlyIds == null || it.id in options.onlyIds }
            val outDir = File(context.cacheDir, "exports").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() }
            }
            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
            val outFile = File(outDir, "unquiet-mile-locations_$stamp.zip")
            var photoCount = 0

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
                val dtos = locations.mapIndexed { index, loc ->
                    val folder = "locations/%03d-%s".format(index + 1, slug(loc.realName.ifBlank { loc.fictionalName }))
                    val photos = dao.photosFor(loc.id)
                    val notes = if (options.includeVoiceNotes) dao.voiceNotesFor(loc.id) else emptyList()

                    val photoDtos = photos.mapIndexedNotNull { i, p ->
                        val src = repo.mediaFile(p.fileName)
                        if (!src.exists()) return@mapIndexedNotNull null
                        val resize = options.resizePhotos && p.fileName.endsWith(".jpg", true)
                        val ext = if (resize) "jpg" else src.extension.ifEmpty { "jpg" }
                        val name = "$folder/${if (p.kind == "victorian") "victorian" else "photo"}-%02d.$ext".format(i + 1)
                        zip.putNextEntry(ZipEntry(name))
                        val ok = resize && ImageUtils.writeResized(src, options.maxPhotoDim, zip)
                        if (!ok) src.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        photoCount++
                        photoToDto(p, name)
                    }
                    val noteDtos = notes.mapIndexedNotNull { i, n ->
                        val src = repo.mediaFile(n.fileName)
                        if (!src.exists()) return@mapIndexedNotNull null
                        val name = "$folder/voice-note-%02d.m4a".format(i + 1)
                        zip.putNextEntry(ZipEntry(name))
                        src.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        VoiceNoteDto(n.id, name, iso(n.recordedAt), n.durationMs / 1000.0, n.caption)
                    }
                    locationToDto(loc, folder, photoDtos, noteDtos).copy(
                        arTests = lab.arTestsFor(loc.id).map { t ->
                            ArTestDto(
                                t.id, t.experiment, ArExperiments.byId[t.experiment]?.name ?: t.experiment, t.rating, t.notes,
                                iso(t.testedAt), t.latitude, t.longitude, t.accuracyM, t.headingDeg?.round1(), t.elevationDeg?.round1(),
                            )
                        },
                        audioCues = cues.filter { it.locationId == loc.id }.map { c ->
                            AudioCueDto(c.title, c.kind, c.trigger, c.radiusM.takeIf { c.trigger == AudioTriggers.PLACE }, c.arExperiment)
                        },
                    )
                }

                val manifest = ExportManifest(
                    exportedAt = Instant.now().toString(),
                    appVersion = BuildConfig.VERSION_NAME,
                    privateLocationsIncluded = options.includePrivate,
                    photosResized = options.resizePhotos,
                    locationCount = dtos.size,
                    photoCount = photoCount,
                    locations = dtos,
                )
                zip.text("manifest.json", SurveyRepository.json.encodeToString(ExportManifest.serializer(), manifest))
                zip.text("locations.geojson", geoJson(dtos))
                zip.text("locations.csv", csv(dtos))
                zip.text("README.md", readme(manifest))
            }
            outFile
        }

    private fun ZipOutputStream.text(name: String, body: String) {
        putNextEntry(ZipEntry(name))
        write(body.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun photoToDto(p: SurveyPhoto, file: String?) = PhotoDto(
        id = p.id,
        file = file,
        kind = p.kind,
        caption = p.caption,
        takenAt = iso(p.takenAt),
        latitude = p.latitude,
        longitude = p.longitude,
        gpsAccuracyM = p.accuracyM,
        cameraHeadingDeg = p.headingDeg?.round1(),
        cameraHeadingCompass = p.headingDeg?.let { OrientationTracker.cardinal(it) },
        cameraElevationDeg = p.elevationDeg?.round1(),
        rollDeg = p.rollDeg?.round1(),
        featureMarkers = SurveyRepository.decodeMarkers(p.markersJson)
            .map { MarkerDto(it.label, it.note, it.x.round3(), it.y.round3(), it.id) },
    )

    private fun locationToDto(l: SurveyLocation, folder: String?, photos: List<PhotoDto>, notes: List<VoiceNoteDto>) = LocationDto(
        id = l.id,
        folder = folder,
        realName = l.realName,
        fictionalName = l.fictionalName,
        category = l.category,
        tags = l.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        latitude = l.latitude,
        longitude = l.longitude,
        altitudeM = l.altitudeM?.let { Math.round(it * 10) / 10.0 },
        gpsAccuracyM = l.accuracyM?.round1(),
        arrivalRadiusM = l.arrivalRadiusM,
        cameraHeadingDeg = l.headingDeg?.round1(),
        cameraHeadingCompass = l.headingDeg?.let { OrientationTracker.cardinal(it) },
        cameraElevationDeg = l.elevationDeg?.round1(),
        observations = l.observations,
        suggestedCluePlacement = l.cluePlacement,
        safePublicViewingArea = l.safeViewingArea,
        safetyNotes = l.safetyNotes,
        isPrivate = l.isPrivate,
        visitCount = l.visitCount,
        lastVisitedAt = iso(l.lastVisitedAt),
        createdAt = iso(l.createdAt),
        updatedAt = iso(l.updatedAt),
        mapLink = if (l.latitude != null && l.longitude != null)
            "https://www.openstreetmap.org/?mlat=${l.latitude}&mlon=${l.longitude}#map=19/${l.latitude}/${l.longitude}" else null,
        photos = photos,
        voiceNotes = notes,
    )

    private fun Float.round1() = Math.round(this * 10) / 10f
    private fun Float.round3() = Math.round(this * 1000) / 1000f

    private fun geoJson(locations: List<LocationDto>): String {
        val obj = buildJsonObject {
            put("type", "FeatureCollection")
            putJsonArray("features") {
                locations.filter { it.latitude != null && it.longitude != null }.forEach { l ->
                    addJsonObject {
                        put("type", "Feature")
                        putJsonObject("geometry") {
                            put("type", "Point")
                            putJsonArray("coordinates") { add(l.longitude); add(l.latitude) }
                        }
                        putJsonObject("properties") {
                            put("id", l.id)
                            put("realName", l.realName)
                            put("fictionalName", l.fictionalName)
                            put("category", l.category)
                            put("arrivalRadiusM", l.arrivalRadiusM)
                            put("gpsAccuracyM", l.gpsAccuracyM)
                            put("folder", l.folder)
                            put("photoCount", l.photos.size)
                        }
                    }
                }
            }
        }
        return SurveyRepository.json.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), obj)
    }

    private fun csv(locations: List<LocationDto>): String {
        fun q(v: Any?): String {
            val s = v?.toString() ?: ""
            return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        }
        val header = listOf("id", "realName", "fictionalName", "category", "latitude", "longitude", "gpsAccuracyM",
            "arrivalRadiusM", "cameraHeadingDeg", "photoCount", "observations", "suggestedCluePlacement",
            "safePublicViewingArea", "safetyNotes", "folder")
        val rows = locations.map { l ->
            listOf(l.id, l.realName, l.fictionalName, l.category, l.latitude, l.longitude, l.gpsAccuracyM,
                l.arrivalRadiusM, l.cameraHeadingDeg, l.photos.size, l.observations, l.suggestedCluePlacement,
                l.safePublicViewingArea, l.safetyNotes, l.folder).joinToString(",") { q(it) }
        }
        return (listOf(header.joinToString(",")) + rows).joinToString("\r\n")
    }

    private fun readme(m: ExportManifest): String = """
        # The Unquiet Mile: location survey

        Exported ${m.exportedAt} from the Location Creator (app ${m.appVersion}).
        ${m.locationCount} locations and ${m.photoCount} images, collected on foot in ${m.region}.

        These are real places the player can safely walk to. They are raw material for a
        location-based Victorian mystery game: each one may later become a scene, a clue
        site or an encounter. None of them has been assigned to a story yet.

        ## What is in this archive

        - `manifest.json`: everything, in one structured file. Start here.
        - `locations.geojson`: the same points for map tools.
        - `locations.csv`: a quick spreadsheet view.
        - `locations/NNN-name/`: the photos (`photo-NN.jpg`), any Victorian artwork
          (`victorian-NN.*`) and voice notes (`voice-note-NN.m4a`) for each location.
          Each file path is also listed in `manifest.json`.

        ## Field guide

        - `realName` is what the place is today; `fictionalName` is its Victorian
          counterpart, if one has been chosen.
        - `latitude`/`longitude` are WGS84. `gpsAccuracyM` is the GPS error radius in
          metres when recorded. `arrivalRadiusM` is how close the player must get.
        - `cameraHeadingDeg` is the compass direction the camera faced (0 = north,
          90 = east). `cameraElevationDeg` is the tilt above (+) or below (-) the horizon.
        - `featureMarkers` mark spots inside a photo (a window, a doorway, a rooftop)
          where something could later be placed in augmented reality. `x` and `y` go
          from 0 to 1 across the upright image, starting at the top-left corner.
        - `arTests` record AR Laboratory trials at the place: which effect was tried
          (`experiment`), and whether it `works`, was `shaky` or `fails` there.
        - `audioCues` list test sounds linked to the place and what triggers them.
        - `safePublicViewingArea` and `safetyNotes` describe where the player should
          stand. Never design a step that needs trespassing, crossing a dangerous road
          or visiting at night.
        ${if (m.privateLocationsIncluded) "- This export INCLUDES locations marked private (such as home). Do not share it further." else "- Locations marked private (such as home) were left out of this export."}
        ${if (m.photosResized) "- Photos were shrunk to at most 2048 px for easier upload; originals stay on the phone." else ""}

        ## Sending changes back

        An edited `manifest.json` (for example with `fictionalName`, `suggestedCluePlacement`
        or tags filled in) can be imported back into the app. Keep each `id` unchanged.
    """.trimIndent()

    /** Imports a ZIP made by [export], or a bare manifest.json. Matching ids are updated in place. */
    suspend fun import(context: Context, repo: SurveyRepository, uri: Uri): ImportResult =
        withContext(Dispatchers.IO) {
            val tmp = File(context.cacheDir, "import-${System.currentTimeMillis()}.tmp")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                } ?: error("Couldn't open that file.")
                val isZip = tmp.inputStream().use { s -> ByteArray(2).also { s.read(it) } }
                    .contentEquals(byteArrayOf('P'.code.toByte(), 'K'.code.toByte()))
                if (isZip) {
                    ZipFile(tmp).use { zf ->
                        val entry = zf.getEntry("manifest.json")
                            ?: error("This ZIP has no manifest.json, so it wasn't made by the Location Creator.")
                        val text = zf.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                        applyManifest((context.applicationContext as UnquietApp).database.labDao(), repo, parse(text)) { path -> path?.let { zf.getEntry(it) }?.let { e -> { zf.getInputStream(e) } } }
                    }
                } else {
                    applyManifest((context.applicationContext as UnquietApp).database.labDao(), repo, parse(tmp.readText())) { null }
                }
            } finally {
                tmp.delete()
            }
        }

    private fun parse(text: String): ExportManifest {
        val m = runCatching { SurveyRepository.json.decodeFromString(ExportManifest.serializer(), text) }
            .getOrElse { throw IllegalStateException("The manifest couldn't be read: ${it.message}") }
        if (m.format != EXPORT_FORMAT) error("This isn't a Location Creator manifest (format '${m.format}').")
        return m
    }

    private suspend fun applyManifest(
        lab: com.unquietmile.app.data.LabDao,
        repo: SurveyRepository,
        manifest: ExportManifest,
        open: (String?) -> (() -> java.io.InputStream)?,
    ): ImportResult {
        val dao = repo.dao
        var locs = 0; var photos = 0; var notes = 0; var skipped = 0
        val now = System.currentTimeMillis()
        for (dto in manifest.locations) {
            val id = safeId(dto.id)
            val existing = dao.getLocation(id)
            val loc = SurveyLocation(
                id = id,
                createdAt = parseIso(dto.createdAt) ?: existing?.createdAt ?: now,
                updatedAt = now,
                realName = dto.realName,
                fictionalName = dto.fictionalName,
                category = dto.category,
                tags = dto.tags.joinToString(", "),
                latitude = dto.latitude ?: existing?.latitude,
                longitude = dto.longitude ?: existing?.longitude,
                altitudeM = dto.altitudeM ?: existing?.altitudeM,
                accuracyM = dto.gpsAccuracyM ?: existing?.accuracyM,
                headingDeg = dto.cameraHeadingDeg ?: existing?.headingDeg,
                elevationDeg = dto.cameraElevationDeg ?: existing?.elevationDeg,
                arrivalRadiusM = dto.arrivalRadiusM,
                observations = dto.observations,
                cluePlacement = dto.suggestedCluePlacement,
                safeViewingArea = dto.safePublicViewingArea,
                safetyNotes = dto.safetyNotes,
                isPrivate = dto.isPrivate,
                visitCount = maxOf(dto.visitCount, existing?.visitCount ?: 0),
                lastVisitedAt = parseIso(dto.lastVisitedAt) ?: existing?.lastVisitedAt,
            )
            dao.upsertLocation(loc)
            locs++

            for (p in dto.photos) {
                val pid = safeId(p.id)
                val existingPhoto = dao.getPhoto(pid)
                var fileName = existingPhoto?.fileName
                val source = open(p.file)
                if (source != null) {
                    val ext = p.file?.substringAfterLast('.', "jpg")?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "jpg"
                    val target = repo.photoPath(pid, ext)
                    source().use { input -> repo.prepareMediaFile(target).outputStream().use { input.copyTo(it) } }
                    fileName = target
                }
                if (fileName == null) { skipped++; continue }
                dao.upsertPhoto(
                    SurveyPhoto(
                        id = pid,
                        locationId = id,
                        fileName = fileName,
                        takenAt = parseIso(p.takenAt) ?: existingPhoto?.takenAt ?: now,
                        latitude = p.latitude,
                        longitude = p.longitude,
                        accuracyM = p.gpsAccuracyM,
                        headingDeg = p.cameraHeadingDeg,
                        elevationDeg = p.cameraElevationDeg,
                        rollDeg = p.rollDeg,
                        caption = p.caption,
                        kind = p.kind,
                        markersJson = SurveyRepository.encodeMarkers(
                            p.featureMarkers.map {
                                FeatureMarker(it.id ?: UUID.randomUUID().toString(), it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f), it.label, it.note)
                            }
                        ),
                    )
                )
                photos++
            }

            for (n in dto.voiceNotes) {
                val nid = safeId(n.id)
                val existingNote = dao.getVoiceNote(nid)
                var fileName = existingNote?.fileName
                val source = open(n.file)
                if (source != null) {
                    val target = repo.audioPath(nid)
                    source().use { input -> repo.prepareMediaFile(target).outputStream().use { input.copyTo(it) } }
                    fileName = target
                }
                if (fileName == null) { skipped++; continue }
                dao.upsertVoiceNote(
                    VoiceNote(nid, id, fileName, parseIso(n.recordedAt) ?: now, (n.durationSec * 1000).toLong(), n.caption)
                )
                notes++
            }

            for (t in dto.arTests) {
                lab.upsertArTest(
                    ArTestResult(
                        id = safeId(t.id), locationId = id, experiment = t.experiment, rating = t.rating, notes = t.notes,
                        testedAt = parseIso(t.testedAt) ?: now, latitude = t.latitude, longitude = t.longitude,
                        accuracyM = t.gpsAccuracyM, headingDeg = t.cameraHeadingDeg, elevationDeg = t.cameraElevationDeg,
                    )
                )
            }
        }
        return ImportResult(locs, photos, notes, skipped)
    }
}
