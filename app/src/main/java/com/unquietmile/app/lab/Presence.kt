package com.unquietmile.app.lab

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

const val PRESENCE_FORMAT = "unquiet-mile-presence"

/** Tuning for one "presence and lantern" encounter. See docs/PRESENCE_FORMAT.md. */
@Serializable
data class PresenceConfig(
    val format: String = PRESENCE_FORMAT,
    val formatVersion: Int = 1,
    val id: String,
    val name: String = "",
    val placeholder: Boolean = false,
    val darkness: Float = 0.96f,
    val fadeInSec: Float = 4f,
    /** Fraction of the screen width. */
    val lanternRadius: Float = 0.28f,
    val lanternFlicker: Float = 0.35f,
    val clue: PresenceClue = PresenceClue(),
    val whisperAudio: String? = null,
    val whisperVolume: Float = 0.6f,
    val foundAudio: String? = null,
    val foundText: String = "",
)

@Serializable
data class PresenceClue(
    val headingOffsetDeg: Float = 35f,
    val elevationOffsetDeg: Float = -10f,
    val icon: String = "envelope",
    val holdSec: Float = 1f,
)

/** Loads bundled and imported JSON packages of one kind (living sculptures, presences…). */
class LabPackageStore<T>(
    private val assetDir: String,
    private val entryName: String,
    private val parser: (String) -> T,
    private val idOf: (T) -> String,
) {
    private fun dir(context: Context) = File(context.filesDir, assetDir).apply { mkdirs() }
    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64)

    suspend fun all(context: Context): List<T> = withContext(Dispatchers.IO) {
        val bundled = context.assets.list(assetDir).orEmpty().filter { it.endsWith(".json") }.mapNotNull { name ->
            runCatching { parser(context.assets.open("$assetDir/$name").use { it.readBytes().decodeToString() }) }.getOrNull()
        }
        val imported = dir(context).listFiles()?.filter { it.isDirectory }?.mapNotNull { d ->
            runCatching { parser(File(d, entryName).readText()) }.getOrNull()
        }.orEmpty()
        bundled.filter { b -> imported.none { idOf(it) == idOf(b) } } + imported
    }

    /** Folder of an imported package (for its audio), or null for bundled ones. */
    fun folder(context: Context, id: String): File? = File(dir(context), safe(id)).takeIf { File(it, entryName).exists() }

    /** Imports a bare JSON file or a ZIP holding [entryName] plus audio. Returns the parsed package. */
    suspend fun import(context: Context, uri: Uri): T = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't open that file.")
        val isZip = bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (!isZip) {
            val p = parser(bytes.decodeToString())
            val d = File(dir(context), safe(idOf(p))).apply { mkdirs() }
            File(d, entryName).writeBytes(bytes)
            return@withContext p
        }
        val tmp = File(context.cacheDir, "lab-import.zip").apply { writeBytes(bytes) }
        try {
            java.util.zip.ZipFile(tmp).use { zf ->
                val entry = zf.getEntry(entryName) ?: error("The ZIP has no $entryName.")
                val p = parser(zf.getInputStream(entry).use { it.readBytes().decodeToString() })
                val d = File(dir(context), safe(idOf(p)))
                d.deleteRecursively(); d.mkdirs()
                for (e in zf.entries()) {
                    if (e.isDirectory) continue
                    val target = File(d, e.name)
                    if (!target.canonicalPath.startsWith(d.canonicalPath + File.separator)) continue
                    target.parentFile?.mkdirs()
                    zf.getInputStream(e).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
                p
            }
        } finally { tmp.delete() }
    }
}

object PresenceLibrary {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun parse(text: String): PresenceConfig {
        val p = json.decodeFromString(PresenceConfig.serializer(), text)
        require(p.format == PRESENCE_FORMAT) { "This isn't a presence file." }
        return p
    }

    val store = LabPackageStore("presence", "presence.json", ::parse) { it.id }
}
