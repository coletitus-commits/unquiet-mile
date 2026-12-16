package com.unquietmile.app.story

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.location.Location
import androidx.core.app.NotificationCompat
import com.unquietmile.app.MainActivity
import com.unquietmile.app.R
import com.unquietmile.app.UnquietApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.InputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Owns the active case: loads packages, keeps the engine fed with walking statistics and position,
 * saves progress, and turns story events into notifications and narration.
 * All engine access happens on the main thread.
 */
class CaseManager(
    private val app: UnquietApp,
    /** Sub-folder for a separate instance (the Mechanics Sandbox uses "sandbox"); null for the real story. */
    root: String? = null,
    /** Forces a play mode, so the sandbox always offers dialogues and puzzles interactively. */
    private val forceMode: String? = null,
) {
    private val base = if (root == null) app.filesDir else File(app.filesDir, root)
    val store = PackageStore(app, File(base, "packages"))
    val isSandbox = root != null

    /** Spectacles state the engine can test with the veil and lens conditions. */
    @Volatile var veil: Boolean = false
    @Volatile var lens: String = "observer"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val stateDir = File(base, "story").apply { mkdirs() }
    private val narrator by lazy { Narrator(app) }

    var progress: WorldProgress = WorldProgress()
        private set
    var engine: CaseEngine? = null
        private set

    /** Bumped after every change so Compose screens recompose. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    /** Places the player is standing at right now. */
    private val _here = MutableStateFlow<Set<String>>(emptySet())
    val here: StateFlow<Set<String>> = _here

    private var lastPosition: Location? = null
    private var loaded = false

    // ------------------------------------------------------------ loading

    suspend fun ensureLoaded() = mutex.withLock {
        if (loaded) return@withLock
        progress = withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString(WorldProgress.serializer(), File(stateDir, "progress.json").readText()) }.getOrNull()
        } ?: WorldProgress()
        progress.activeCase?.let { loadCase(it) }
        loaded = true
        bump()
    }

    private suspend fun loadCase(caseId: String): Boolean {
        val (case, cover, state) = withContext(Dispatchers.IO) {
            Triple(store.case(caseId), store.cover(caseId), readState(caseId))
        }
        if (case == null || cover == null) return false
        val worldId = cover.s("world") ?: return false
        val world = withContext(Dispatchers.IO) { store.world(worldId) } ?: return false
        val st = state ?: return false
        engine = CaseEngine(CaseDef(case, cover), WorldDef(world), st, progress)
        return true
    }

    private fun readState(caseId: String): CaseState? = runCatching {
        json.decodeFromString(CaseState.serializer(), File(stateDir, "case-${safe(caseId)}.json").readText())
    }.getOrNull()

    private suspend fun save() {
        val p = json.encodeToString(WorldProgress.serializer(), progress)
        val s = engine?.let { json.encodeToString(CaseState.serializer(), it.state) to it.state.caseId }
        withContext(Dispatchers.IO) {
            File(stateDir, "progress.json").writeText(p)
            s?.let { (text, id) -> File(stateDir, "case-${safe(id)}.json").writeText(text) }
        }
    }

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun bump() { _version.value++ }

    // ------------------------------------------------------------ packages

    suspend fun install(input: InputStream): PackageStore.Installed {
        val result = withContext(Dispatchers.IO) { store.install(input) }
        bump()
        return result
    }

    /** Installs the bundled test world and test case. */
    suspend fun installTestPackages() {
        withContext(Dispatchers.IO) {
            for (name in listOf("test-borough.umworld", "misplaced-hour.umcase")) {
                app.assets.open("packages/$name").use { store.install(it) }
            }
        }
        bump()
    }

    fun covers(): List<JsonObject> = store.installedCovers()
    fun worlds(): List<JsonObject> = store.installedWorlds()
    fun hasWorld(id: String?) = id != null && store.world(id) != null

    suspend fun startCase(caseId: String) = mutex.withLock {
        val cover = store.cover(caseId) ?: return@withLock
        val stats = readStats()
        val existing = readState(caseId)
        val state = if (existing != null && existing.verdict == null) existing else CaseState(
            caseId = caseId,
            worldId = cover.s("world") ?: "",
            startedAt = System.currentTimeMillis(),
            lifetimeAtStartM = stats.lifetimeM,
        )
        progress.activeCase = caseId
        withContext(Dispatchers.IO) {
            File(stateDir, "case-${safe(caseId)}.json").writeText(json.encodeToString(CaseState.serializer(), state))
        }
        loadCase(caseId)
        refreshLocked()
    }

    suspend fun abandonCase() = mutex.withLock {
        val e = engine ?: return@withLock
        withContext(Dispatchers.IO) { File(stateDir, "case-${safe(e.state.caseId)}.json").delete() }
        progress.activeCase = null
        engine = null
        save()
        bump()
    }

    suspend fun closeCaseView() = mutex.withLock {
        progress.activeCase = null
        engine = null
        save()
        bump()
    }

    /** Sandbox: wipes the active case's progress for some mechanics without touching anything else. */
    suspend fun resetParts(block: (CaseState) -> Unit) = mutex.withLock {
        val e = engine ?: return@withLock
        block(e.state)
        afterChange(e)
    }

    /** Sandbox: replaces the case state with a fresh one. */
    suspend fun restartCase() {
        val id = engine?.state?.caseId ?: return
        mutex.withLock {
            withContext(Dispatchers.IO) { File(stateDir, "case-${safe(id)}.json").delete() }
            engine = null
        }
        startCase(id)
    }

    // ------------------------------------------------------------ the engine feed

    private data class Snapshot(val todayM: Double, val weekM: Double, val lifetimeM: Double)

    private suspend fun readStats(): Snapshot {
        val days = app.database.trackingDao().allDays()
        val dev = app.prefs.devMode.value
        val today = LocalDate.now()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        fun m(d: com.unquietmile.app.data.DailyTotal) = d.distanceM + if (dev) d.simulatedM else 0.0
        return Snapshot(
            todayM = days.filter { it.day == today.toString() }.sumOf { m(it) },
            weekM = days.filter { runCatching { !LocalDate.parse(it.day).isBefore(weekStart) }.getOrDefault(false) }.sumOf { m(it) },
            lifetimeM = days.sumOf { m(it) },
        )
    }

    private suspend fun updateEnv(e: CaseEngine) {
        val s = readStats()
        val p = app.prefs
        val pos = lastPosition
        e.env = EngineEnv(
            todayM = s.todayM,
            weekM = s.weekM,
            lifetimeM = s.lifetimeM,
            mode = forceMode ?: p.playMode.value,
            intensity = p.intensity.value,
            now = System.currentTimeMillis(),
            daylight = Daylight.isDaylight(pos?.latitude ?: 38.402, pos?.longitude ?: -122.824, System.currentTimeMillis()),
            investigatorName = p.investigatorName.value.ifBlank { "Investigator" },
            investigatorAddress = p.investigatorAddress.value,
            veil = veil,
            lens = lens,
        )
    }

    /** Re-evaluates the case. Call after walking, on opening the app, or after any change. */
    suspend fun refresh() = mutex.withLock { refreshLocked() }

    private suspend fun refreshLocked() {
        val e = engine ?: return bump()
        updateEnv(e)
        e.tick()
        afterChange(e)
    }

    /** Runs a player action against the engine, then saves and reports what happened. */
    suspend fun act(block: (CaseEngine) -> Unit) = mutex.withLock {
        val e = engine ?: return@withLock
        updateEnv(e)
        withContext(Dispatchers.Main) { block(e) }
        afterChange(e)
    }

    private suspend fun afterChange(e: CaseEngine) {
        val events = e.events.toList()
        e.events.clear()
        save()
        bump()
        withContext(Dispatchers.Main) { deliver(e, events) }
    }

    // ------------------------------------------------------------ position

    /** Resolves where each world place really is: the pack's locationId, or the player's binding. */
    suspend fun placeLocations(): Map<String, com.unquietmile.app.data.SurveyLocation> {
        val e = engine ?: return emptyMap()
        val dao = app.repository.dao
        val out = HashMap<String, com.unquietmile.app.data.SurveyLocation>()
        for ((id, place) in e.world.places) {
            val locId = place.s("locationId") ?: progress.bindings[id] ?: continue
            dao.getLocation(locId)?.let { out[id] = it }
        }
        return out
    }

    suspend fun bind(placeId: String, locationId: String?) = mutex.withLock {
        if (locationId == null) progress.bindings.remove(placeId) else progress.bindings[placeId] = locationId
        save()
        bump()
    }

    private val lastArrival = HashMap<String, Long>()

    /** Called with every GPS fix (from the expedition service or an open screen). */
    suspend fun onPosition(location: Location) {
        lastPosition = location
        val e = engine ?: return
        if (e.closed) return
        val places = placeLocations()
        val now = System.currentTimeMillis()
        val inside = HashSet<String>()
        for ((placeId, loc) in places) {
            val lat = loc.latitude ?: continue
            val lon = loc.longitude ?: continue
            val out = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, lat, lon, out)
            val radius = (e.world.places[placeId]?.i("arrivalRadiusM") ?: loc.arrivalRadiusM).toFloat()
            val slack = (if (location.hasAccuracy()) location.accuracy else 20f).coerceAtMost(25f)
            if (out[0] <= radius + slack * 0.5f) inside += placeId
        }
        _here.value = inside
        for (placeId in inside) {
            if (now - (lastArrival[placeId] ?: 0L) < 30 * 60_000L) continue
            lastArrival[placeId] = now
            mutex.withLock {
                updateEnv(e)
                withContext(Dispatchers.Main) { e.recordVisit(placeId) }
                val open = e.encountersAt(placeId)
                afterChange(e)
                if (open.isNotEmpty()) {
                    notify(open.first().s("notification") ?: "Evidence may be nearby", 200 + placeId.hashCode() % 100)
                }
            }
        }
    }

    /** Developer tool: pretend to arrive at a place. */
    suspend fun simulateArrival(placeId: String) = mutex.withLock {
        val e = engine ?: return@withLock
        updateEnv(e)
        withContext(Dispatchers.Main) { e.recordVisit(placeId) }
        _here.value = _here.value + placeId
        afterChange(e)
    }

    // ------------------------------------------------------------ narration and notifications

    fun speakLine(e: CaseEngine, lineId: String) {
        val line = e.case.lines[lineId] ?: return
        val speaker = line.s("speaker")
        val voice = (e.case.characters[speaker] ?: e.world.characters[speaker])?.o("voice")
        val audio = e.asset(line["audio"])?.let { assetFile(e, it) }
        narrator.speak(
            e.text(line["text"]), audio,
            pitch = voice?.d("ttsPitch")?.toFloat() ?: 1f,
            rate = voice?.d("ttsRate")?.toFloat() ?: 1f,
        )
    }

    fun speakText(text: String, audio: File?, pitch: Float, rate: Float) = narrator.speak(text, audio, pitch, rate)

    fun stopSpeaking() = narrator.stop()

    fun assetFile(e: CaseEngine, path: String): File? {
        if (path.contains("..")) return null
        val inCase = File(store.caseDir(e.case.id), path)
        if (inCase.exists()) return inCase
        val inWorld = File(store.worldDir(e.world.id), path)
        return if (inWorld.exists()) inWorld else null
    }

    private fun deliver(e: CaseEngine, events: List<StoryEvent>) {
        val narrate = app.prefs.narration.value
        for (ev in events) {
            when (ev) {
                is StoryEvent.Letter -> {
                    val note = e.case.letters[ev.id]?.s("notification") ?: "A letter has arrived"
                    notify(note, 100 + (e.state.letters.size % 50))
                }
                is StoryEvent.Line -> if (narrate) speakLine(e, ev.id)
                is StoryEvent.ConclusionOpened -> notify("You may now present your theory", 300)
                else -> {}
            }
        }
    }

    private fun notify(text: String, id: Int) {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("story", "Story", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, "story")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("The Unquiet Mile")
            .setContentText(text.take(60))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(id, n) }
    }
}
