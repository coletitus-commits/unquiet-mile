package com.unquietmile.app.story

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Installs world packs (.umworld) and sealed case packages (.umcase) into the app's private storage.
 * Sealed content is never shown anywhere except through the story engine.
 */
class PackageStore(context: Context, private val root: File = File(context.filesDir, "packages")) {
    private val worlds = File(root, "worlds")
    private val cases = File(root, "cases")
    private val json = Json { ignoreUnknownKeys = true }

    data class Installed(val kind: String, val id: String, val title: String)

    fun worldDir(id: String) = File(worlds, safe(id))
    fun caseDir(id: String) = File(cases, safe(id))

    fun world(id: String): JsonObject? = read(File(worldDir(id), "world.json"))
    fun cover(id: String): JsonObject? = read(File(caseDir(id), "cover.json"))
    fun case(id: String): JsonObject? = read(File(caseDir(id), "case.json"))

    fun installedWorlds(): List<JsonObject> =
        worlds.listFiles()?.mapNotNull { read(File(it, "world.json")) } ?: emptyList()

    fun installedCovers(): List<JsonObject> =
        cases.listFiles()?.mapNotNull { read(File(it, "cover.json")) } ?: emptyList()

    /** Installs either kind of package, detected from its contents. */
    fun install(input: InputStream): Installed {
        val files = unzip(input)
        files["sealed.bin"]?.let { blob ->
            val cover = files["cover.json"] ?: error("This case package has no cover.")
            val inner = unzip(ByteArrayInputStream(unseal(blob)))
            val coverJson = parse(cover)
            if (coverJson.s("format") != "unquiet-mile-case") error("Not an Unquiet Mile case package.")
            val id = coverJson.s("id") ?: error("The case has no id.")
            if (inner["case.json"] == null) error("The sealed case is incomplete.")
            val dir = caseDir(id)
            write(dir, inner + ("cover.json" to cover))
            return Installed("case", id, coverJson.s("title") ?: id)
        }
        files["world.json"]?.let { w ->
            val world = parse(w)
            if (world.s("format") != "unquiet-mile-world") error("Not an Unquiet Mile world pack.")
            val id = world.s("id") ?: error("The world pack has no id.")
            write(worldDir(id), files)
            return Installed("world", id, world.s("title") ?: id)
        }
        error("This file isn't a world pack or a case package.")
    }

    /** Installs an unsealed test pack (used only for bundled sandbox content). */
    fun installUnsealed(kind: String, id: String, files: Map<String, ByteArray>) {
        write(if (kind == "world") worldDir(id) else caseDir(id), files)
    }

    fun uninstallCase(id: String) { caseDir(id).deleteRecursively() }

    private fun write(dir: File, files: Map<String, ByteArray>) {
        val tmp = File(dir.parentFile, dir.name + ".tmp").apply { deleteRecursively(); mkdirs() }
        for ((name, bytes) in files) {
            if (!allowed(name)) continue
            val f = File(tmp, name)
            if (!f.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) continue
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
        }
        dir.deleteRecursively()
        tmp.renameTo(dir)
    }

    private fun allowed(name: String) =
        !name.contains("..") && !name.startsWith("/") &&
            (name == "case.json" || name == "cover.json" || name == "world.json" || name.startsWith("assets/"))

    private fun unzip(input: InputStream): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) {
                    val bytes = z.readBytes()
                    total += bytes.size
                    if (total > 400_000_000) error("Package is too large.")
                    out[e.name] = bytes
                }
            }
        }
        return out
    }

    private fun parse(bytes: ByteArray): JsonObject = json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject

    private fun read(f: File): JsonObject? = runCatching { if (f.exists()) parse(f.readBytes()) else null }.getOrNull()

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    companion object {
        private val MAGIC = "UMSEAL1\n".toByteArray()
        private val KEY = "unquiet-mile/accidental-spoiler-guard/v1 (not a secret)".toByteArray()

        /** Reverses um_package.py's seal: XOR with SHA-256(key || 8-byte big-endian block counter). */
        fun unseal(blob: ByteArray): ByteArray {
            if (blob.size < MAGIC.size || !blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) error("Unrecognised sealed payload.")
            val data = blob.copyOfRange(MAGIC.size, blob.size)
            val out = ByteArray(data.size)
            val md = MessageDigest.getInstance("SHA-256")
            var block = 0L
            var start = 0
            while (start < data.size) {
                md.reset()
                md.update(KEY)
                val counter = ByteArray(8) { i -> (block shr (8 * (7 - i))).toByte() }
                md.update(counter)
                val ks = md.digest()
                val end = minOf(start + 32, data.size)
                for (j in start until end) out[j] = (data[j].toInt() xor ks[j - start].toInt()).toByte()
                start = end
                block++
            }
            return out
        }
    }
}
