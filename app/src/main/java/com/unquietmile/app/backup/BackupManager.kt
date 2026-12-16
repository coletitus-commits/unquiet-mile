package com.unquietmile.app.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.unquietmile.app.BuildConfig
import com.unquietmile.app.MainActivity
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

const val BACKUP_FORMAT = "unquiet-mile-backup"

@Serializable
data class BackupInfo(
    val format: String = BACKUP_FORMAT,
    val formatVersion: Int = 1,
    val createdAt: String = "",
    val appVersion: String = "",
    val databaseVersion: Int = 0,
    val note: String = "Complete backup of The Unquiet Mile: locations, photos, voice notes, walks, AR test results, audio, " +
        "Lens presets and settings. Restore it from Workshop > Backup & restore. Story packages are not included; they are re-added from the app.",
)

data class BackupSummary(val info: BackupInfo, val files: Int, val bytes: Long)

/**
 * Whole-app backup and restore. Copies the database file, the media folder, story progress
 * and settings into one ZIP. Story packages themselves are left out (they are re-imported).
 */
object BackupManager {
    /** Folders under filesDir that are backed up. "packages" is deliberately absent. */
    private val folders = listOf("media", "story")
    /** SharedPreferences files that are backed up. */
    private val prefsFiles = listOf("settings", "lens", "audio")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun create(context: Context, outFile: File): BackupSummary = withContext(Dispatchers.IO) {
        val app = context.applicationContext as UnquietApp
        val db = app.database
        // Fold the write-ahead log into the main file so one file holds everything.
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        val dbFile = context.getDatabasePath(AppDatabase.DB_NAME)
        val info = BackupInfo(
            createdAt = Instant.now().toString(),
            appVersion = BuildConfig.VERSION_NAME,
            databaseVersion = db.openHelper.readableDatabase.version,
        )
        var files = 0
        outFile.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
            fun put(name: String, file: File) {
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                files++
            }
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(json.encodeToString(BackupInfo.serializer(), info).toByteArray())
            zip.closeEntry()
            put("database/${AppDatabase.DB_NAME}", dbFile)
            for (folder in folders) {
                val root = File(context.filesDir, folder)
                root.walkTopDown().filter { it.isFile }.forEach { f ->
                    put("files/$folder/" + f.relativeTo(root).invariantSeparatorsPath, f)
                }
            }
            for (name in prefsFiles) {
                val all = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
                if (all.isEmpty()) continue
                val obj = JsonObject(all.mapNotNull { (k, v) ->
                    when (v) {
                        is Boolean -> k to JsonPrimitive(v)
                        is Number -> k to JsonPrimitive("${v.javaClass.simpleName}:$v")
                        is String -> k to JsonPrimitive("String:$v")
                        else -> null
                    }
                }.toMap())
                zip.putNextEntry(ZipEntry("prefs/$name.json"))
                zip.write(obj.toString().toByteArray())
                zip.closeEntry()
            }
        }
        BackupSummary(info, files, outFile.length())
    }

    /** Reads backup.json from a picked file without changing anything. */
    suspend fun inspect(context: Context, uri: Uri): BackupInfo = withContext(Dispatchers.IO) {
        val tmp = copyToCache(context, uri)
        try { readInfo(tmp) } finally { tmp.delete() }
    }

    private fun copyToCache(context: Context, uri: Uri): File {
        val tmp = File(context.cacheDir, "restore-${System.currentTimeMillis()}.zip")
        context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            ?: error("Couldn't open that file.")
        return tmp
    }

    private fun readInfo(zipFile: File): BackupInfo = runCatching {
        ZipFile(zipFile).use { zf ->
            val e = zf.getEntry("backup.json") ?: error("missing")
            json.decodeFromString(BackupInfo.serializer(), zf.getInputStream(e).use { it.readBytes().decodeToString() })
        }
    }.getOrElse { throw IllegalStateException("This isn't an Unquiet Mile backup. (Location ZIPs go in Survey > Export/Import instead.)") }
        .also { if (it.format != BACKUP_FORMAT) error("This isn't an Unquiet Mile backup.") }

    /**
     * Replaces all app data with the backup, keeping a safety copy of the current data in
     * filesDir/backups/before-restore.zip, then restarts the app. Does not return on success.
     */
    suspend fun restore(context: Context, uri: Uri) {
        val app = context.applicationContext as UnquietApp
        withContext(Dispatchers.IO) {
            val tmp = copyToCache(context, uri)
            try {
                val info = readInfo(tmp)
                val currentDbVersion = app.database.openHelper.readableDatabase.version
                if (info.databaseVersion > currentDbVersion) {
                    error("This backup was made by a newer version of the app (${info.appVersion}). Install that version first.")
                }
                ZipFile(tmp).use { zf ->
                    zf.getEntry("database/${AppDatabase.DB_NAME}") ?: error("The backup has no database in it.")
                }
                // Safety copy of what is on the phone now.
                create(context, File(context.filesDir, "backups/before-restore.zip"))

                app.database.close()
                val dbFile = context.getDatabasePath(AppDatabase.DB_NAME)
                listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm"), File(dbFile.path + "-journal")).forEach { it.delete() }
                for (folder in folders) File(context.filesDir, folder).deleteRecursively()

                ZipFile(tmp).use { zf ->
                    for (entry in zf.entries()) {
                        if (entry.isDirectory) continue
                        val name = entry.name
                        val target: File? = when {
                            name == "database/${AppDatabase.DB_NAME}" -> dbFile
                            name.startsWith("files/") -> {
                                val rel = name.removePrefix("files/")
                                if (folders.none { rel.startsWith("$it/") }) null else File(context.filesDir, rel)
                            }
                            else -> null
                        }
                        if (target != null) {
                            // Refuse paths that try to climb out of the app's folders.
                            val base = if (target == dbFile) dbFile.parentFile!! else context.filesDir
                            if (!target.canonicalPath.startsWith(base.canonicalPath + File.separator)) continue
                            target.parentFile?.mkdirs()
                            zf.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                        } else if (name.startsWith("prefs/") && name.endsWith(".json")) {
                            val prefName = name.removePrefix("prefs/").removeSuffix(".json")
                            if (prefName !in prefsFiles) continue
                            val obj = json.parseToJsonElement(zf.getInputStream(entry).use { it.readBytes().decodeToString() }) as? JsonObject ?: continue
                            restorePrefs(context, prefName, obj)
                        }
                    }
                }
            } finally {
                tmp.delete()
            }
        }
        restart(context)
    }

    private fun restorePrefs(context: Context, name: String, obj: JsonObject) {
        val ed = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
        for ((k, v) in obj) {
            val p = v as? JsonPrimitive ?: continue
            if (!p.isString) { p.booleanOrNull?.let { ed.putBoolean(k, it) }; continue }
            val (type, value) = p.content.split(":", limit = 2).let { if (it.size == 2) it[0] to it[1] else "String" to p.content }
            when (type) {
                "Float" -> value.toFloatOrNull()?.let { ed.putFloat(k, it) }
                "Integer" -> value.toIntOrNull()?.let { ed.putInt(k, it) }
                "Long" -> value.toLongOrNull()?.let { ed.putLong(k, it) }
                else -> ed.putString(k, value)
            }
        }
        ed.commit()
    }

    private fun restart(context: Context) {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        exitProcess(0)
    }

    fun fileName(): String = "unquiet-mile-backup_" + SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date()) + ".zip"

}
