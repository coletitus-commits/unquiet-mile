package com.unquietmile.app.lab

import android.content.Context
import android.net.Uri
import com.unquietmile.app.data.FeatureMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

const val SCULPTURE_FORMAT = "unquiet-mile-sculpture"

/**
 * A "living sculpture" encounter: who the figures are, how they move and sound, and what they say.
 * ChatGPT can write these files; the app speaks the lines but never shows them unless the file is a placeholder.
 */
@Serializable
data class SculpturePackage(
    val format: String = SCULPTURE_FORMAT,
    val formatVersion: Int = 1,
    val id: String,
    val name: String = "",
    /** Placeholder packages may show their lines on screen; real ones never do. */
    val placeholder: Boolean = false,
    val geofence: Geofence? = null,
    /** Top to bottom, matching the "Head" markers on the photo from top to bottom. */
    val figures: List<SculptureFigure> = emptyList(),
    val lines: List<SculptureLine> = emptyList(),
    val pauseSec: Range = Range(1.5f, 5f),
    val loopPauseSec: Float = 12f,
)

@Serializable
data class Geofence(val latitude: Double, val longitude: Double, val radiusM: Float = 35f)

@Serializable
data class Range(val min: Float, val max: Float)

@Serializable
data class SculptureFigure(
    val id: String,
    val name: String = "",
    val personality: String = "",
    val voice: VoiceStyle = VoiceStyle(),
    /** #RRGGBB */
    val eyeColor: String = "#FF6A2A",
    /** How far the figure sways, degrees. */
    val swayDeg: Float = 2f,
    /** How far the head turns, as a fraction of its width. */
    val headTurn: Float = 0.1f,
    /** Chance (0..1) of glancing at the player between lines. */
    val glanceAtPlayer: Float = 0.1f,
    /** Eye positions relative to the head centre, in head radii. Default: two eyes slightly above centre. */
    val eyes: List<List<Float>> = listOf(listOf(-0.45f, -0.2f), listOf(0.45f, -0.2f)),
    /** Where the jaw hinges, in head radii below the head centre. */
    val jawLine: Float = 0.35f,
)

@Serializable
data class VoiceStyle(
    val pitch: Float = 1f,
    val rate: Float = 1f,
    /** -1 left .. +1 right, added to the figure's direction. */
    val pan: Float = 0f,
)

@Serializable
data class SculptureLine(
    val speaker: String,
    val text: String = "",
    /** Recorded audio file, relative to the package's folder (e.g. "audio/0001.mp3"). Falls back to the phone's voice. */
    val audio: String? = null,
    /** Another figure's id, "player", or null. */
    val lookAt: String? = null,
)

/** Where one figure sits in the reference photo, in 0..1 image coordinates (y measured on the image height). */
data class FigureLayout(val headX: Float, val headY: Float, val headR: Float, val bandTop: Float, val bandBottom: Float)

object SculptureLayout {
    /**
     * Builds one layout per figure from "Head" markers (sorted top to bottom). The head radius is a fraction
     * of the gap between heads; each figure's band runs from its head top to the next head's top.
     * [aspect] is image height / width, so radii stay round.
     */
    fun fromMarkers(markers: List<FeatureMarker>, figureCount: Int, aspect: Float): List<FigureLayout>? {
        val heads = markers.filter { it.label.trim().equals("head", ignoreCase = true) }.sortedBy { it.y }
        if (heads.isEmpty() || figureCount == 0) return null
        val used = heads.take(figureCount)
        val gaps = used.zipWithNext { a, b -> b.y - a.y }
        val gap = if (gaps.isEmpty()) 0.25f else gaps.average().toFloat()
        val r = (gap * 0.21f).coerceIn(0.02f, 0.2f)
        return used.mapIndexed { i, h ->
            val top = (h.y - r).coerceAtLeast(0f)
            val bottom = used.getOrNull(i + 1)?.let { it.y - r } ?: 1f
            FigureLayout(h.x, h.y, r, top, bottom)
        }
    }
}

object SculptureLibrary {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun parse(text: String): SculpturePackage {
        val p = json.decodeFromString(SculpturePackage.serializer(), text)
        require(p.format == SCULPTURE_FORMAT) { "This isn't a living-sculpture file." }
        require(p.figures.isNotEmpty()) { "The file has no figures." }
        return p
    }

    private fun dir(context: Context) = File(context.filesDir, "sculptures").apply { mkdirs() }

    suspend fun all(context: Context): List<SculpturePackage> = withContext(Dispatchers.IO) {
        val bundled = context.assets.list("sculptures").orEmpty().filter { it.endsWith(".json") }.mapNotNull { name ->
            runCatching { parse(context.assets.open("sculptures/$name").use { it.readBytes().decodeToString() }) }.getOrNull()
        }
        val imported = dir(context).listFiles()?.filter { it.isDirectory }?.mapNotNull { d ->
            runCatching { parse(File(d, "sculpture.json").readText()) }.getOrNull()
        }.orEmpty()
        // An imported package replaces a bundled one with the same id.
        (bundled.filter { b -> imported.none { it.id == b.id } } + imported)
    }

    /** Folder holding an imported package's audio, or null for bundled ones. */
    fun folder(context: Context, id: String): File? =
        File(dir(context), safe(id)).takeIf { File(it, "sculpture.json").exists() }

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64)

    /** Imports a .json file, or a .zip holding sculpture.json plus audio. Returns the package name. */
    suspend fun import(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't open that file.")
        val isZip = bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (!isZip) {
            val p = parse(bytes.decodeToString())
            val d = File(dir(context), safe(p.id)).apply { mkdirs() }
            File(d, "sculpture.json").writeBytes(bytes)
            return@withContext p.name.ifBlank { p.id }
        }
        val tmp = File(context.cacheDir, "sculpture-import.zip").apply { writeBytes(bytes) }
        try {
            java.util.zip.ZipFile(tmp).use { zf ->
                val entry = zf.getEntry("sculpture.json") ?: error("The ZIP has no sculpture.json.")
                val p = parse(zf.getInputStream(entry).use { it.readBytes().decodeToString() })
                val d = File(dir(context), safe(p.id))
                d.deleteRecursively(); d.mkdirs()
                for (e in zf.entries()) {
                    if (e.isDirectory) continue
                    val target = File(d, e.name)
                    if (!target.canonicalPath.startsWith(d.canonicalPath + File.separator)) continue
                    target.parentFile?.mkdirs()
                    zf.getInputStream(e).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
                p.name.ifBlank { p.id }
            }
        } finally { tmp.delete() }
    }
}
