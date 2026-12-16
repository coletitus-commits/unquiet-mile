package com.unquietmile.app.sandbox

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.location.Location
import androidx.core.app.NotificationCompat
import com.unquietmile.app.MainActivity
import com.unquietmile.app.R
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.story.CaseManager
import com.unquietmile.app.story.s
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * The Mechanics Sandbox on Android: the shared sandbox data, a separate story engine running the
 * test exploration pack (so the real story is never touched), and the ported rules.
 */
class Sandbox(private val app: UnquietApp) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val dir = File(app.filesDir, "sandbox").apply { mkdirs() }
    private val stateFile = File(dir, "state.json")

    val data: SandboxData by lazy {
        SandboxData(json.parseToJsonElement(app.assets.open("sandbox/sandbox.json").use { it.readBytes().toString(Charsets.UTF_8) }).jsonObject)
    }

    /** A second story engine, rooted in files/sandbox, always in interactive (detective) mode. */
    val cases = CaseManager(app, root = "sandbox", forceMode = "detective")

    var state = SandboxState()
        private set
    val rules: SandboxRules get() = SandboxRules(data, state).also { it.still = _safe.value; it.veil = _veil.value }

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version
    private val _veil = MutableStateFlow(false)
    val veil: StateFlow<Boolean> = _veil
    private val _lens = MutableStateFlow("observer")
    val lens: StateFlow<String> = _lens
    private val _safe = MutableStateFlow(false)
    val safe: StateFlow<Boolean> = _safe
    private var safeAt: Location? = null
    private var lastPosition: Location? = null

    private var ready = false

    /** True once the sandbox has been opened at least once on this phone. */
    val started: Boolean get() = stateFile.exists()

    // ------------------------------------------------------------ loading

    suspend fun ensureReady() {
        val first = mutex.withLock {
            if (ready) return@withLock false
            withContext(Dispatchers.IO) {
                state = runCatching { json.decodeFromString(SandboxState.serializer(), stateFile.readText()) }.getOrNull() ?: SandboxState()
                installBundled()
            }
            ready = true
            true
        }
        if (!first) return
        cases.ensureLoaded()
        if (cases.engine == null) cases.startCase(data.explorePack)
        refresh()
    }

    /** Installs (or updates) the bundled sandbox world and test pack from the app's assets. */
    private fun installBundled() {
        val store = cases.store
        val bundledVersion = assetJson("sandbox/explore-pack/cover.json")?.s("version")
        val installed = store.cover(data.explorePack)?.s("version")
        if (store.world(data.world) != null && installed == bundledVersion) return
        store.installUnsealed("world", data.world, mapOf("world.json" to asset("sandbox/world.json")))
        val files = HashMap<String, ByteArray>()
        files["case.json"] = asset("sandbox/explore-pack/case.json")
        files["cover.json"] = asset("sandbox/explore-pack/cover.json")
        app.assets.list("sandbox/explore-pack/assets/img")?.forEach { name ->
            files["assets/img/$name"] = asset("sandbox/explore-pack/assets/img/$name")
        }
        store.installUnsealed("case", data.explorePack, files)
    }

    private fun asset(path: String) = app.assets.open(path).use { it.readBytes() }
    private fun assetJson(path: String): JsonObject? =
        runCatching { json.parseToJsonElement(asset(path).toString(Charsets.UTF_8)).jsonObject }.getOrNull()

    val packVersion: String get() = cases.store.cover(data.explorePack)?.s("version") ?: "0"

    private suspend fun save() {
        val text = json.encodeToString(SandboxState.serializer(), state)
        withContext(Dispatchers.IO) { stateFile.writeText(text) }
    }

    private fun bump() { _version.value++ }

    // ------------------------------------------------------------ distance

    private data class Real(val lifetimeM: Double, val weekM: Double)

    private suspend fun readReal(): Real {
        val days = app.database.trackingDao().allDays()
        val today = LocalDate.now()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        // Real walking only: the tracker's own developer distance never pays here.
        return Real(
            lifetimeM = days.sumOf { it.distanceM },
            weekM = days.filter { runCatching { !LocalDate.parse(it.day).isBefore(weekStart) }.getOrDefault(false) }.sumOf { it.distanceM },
        )
    }

    /** This week's credited distance: real walking this week plus any simulated distance this week. */
    suspend fun weekMm(): Long {
        val r = readReal()
        return (r.weekM * 1000).toLong() + (state.simWeekMm[SandboxRules.weekKey(ZonedDateTime.now())] ?: 0L)
    }

    /** Pulls in new walking, then lets exploration, commitments and the league react. */
    suspend fun refresh() {
        cases.veil = _veil.value
        cases.lens = _lens.value
        cases.refresh()
        mutex.withLock {
            val real = readReal()
            if (state.baselineRealM == null) state.baselineRealM = real.lifetimeM
            state.realMm = ((real.lifetimeM - (state.baselineRealM ?: 0.0)).coerceAtLeast(0.0) * 1000).toLong()
            val r = rules
            clearFinishedPending()
            val delta = r.totalMm - state.exploredMm
            if (delta > 0) {
                state.exploredMm = r.totalMm
                val before = state.pending
                r.explore(delta, packVersion, System.currentTimeMillis()) { candidates() }
                if (before == null && state.pending != null) notify("Something may be nearby")
            }
            val now = ZonedDateTime.now()
            val wk = (real.weekM * 1000).toLong() + (state.simWeekMm[SandboxRules.weekKey(now)] ?: 0L)
            r.checkCommitment(wk, now)
            val lettersBefore = state.letters.size
            r.checkLeague(wk, now)
            if (state.letters.size > lettersBefore) notify("A letter has arrived")
            save()
        }
        bump()
    }

    /** Spontaneous encounters that could surface now: not done (if once), not cooling down, condition true. */
    fun candidates(): List<String> {
        val e = cases.engine ?: return emptyList()
        val now = System.currentTimeMillis()
        val r = SandboxRules(data, state)
        return data.spontaneous.filter { id ->
            val en = e.case.encountersById[id] ?: return@filter false
            val once = (en["once"] as? JsonPrimitive)?.booleanOrNull ?: true
            !(once && id in e.state.encounters) && !r.onCooldown(e.state.lastCompleted[id], now) && e.cond(en["when"])
        }
    }

    private fun clearFinishedPending() {
        val p = state.pending ?: return
        val done = cases.engine?.state?.lastCompleted?.get(p.encounterId) ?: return
        if (done >= p.at) state.pending = null
    }

    fun caseCurrency(): Int = cases.engine?.state?.currency ?: 0

    fun sovereigns(): Int = rules.sovereigns(caseCurrency())

    // ------------------------------------------------------------ actions

    /** Runs a rules action; returns an error message for the player, or null when it worked. */
    suspend fun act(block: SandboxRules.() -> Unit): String? {
        val result = mutex.withLock {
            val r = rules
            val err = try { r.block(); null } catch (e: SandboxError) { e.message }
            save()
            err
        }
        bump()
        return result
    }

    suspend fun simulate(meters: Int) {
        mutex.withLock {
            val mm = meters * 1000L
            state.simMm += mm
            val wk = SandboxRules.weekKey(ZonedDateTime.now())
            state.simWeekMm[wk] = (state.simWeekMm[wk] ?: 0L) + mm
            state.devSave = true
            state.log.add(0, "Developer: simulated $meters m")
        }
        refresh()
    }

    suspend fun spawnAnomaly(encounterId: String?) {
        val id = encounterId ?: candidates().sorted().firstOrNull() ?: data.spontaneous.firstOrNull() ?: return
        act { spawn(id, System.currentTimeMillis()) }
    }

    suspend fun dismissPending() = act { s.pending = null }

    suspend fun addNote(text: String, kind: String = "observation") = act {
        s.notes.add(0, Note(text.trim(), System.currentTimeMillis(), kind))
    }

    // ------------------------------------------------------------ safety and the Spectacles

    /** "I've stopped somewhere safe." Moving more than 25 m clears it. */
    fun confirmSafe(on: Boolean) {
        _safe.value = on
        safeAt = if (on) lastPosition else null
        if (!on) liftForSafety("You marked yourself as moving")
        bump()
    }

    /** Lowering needs a safe stop. Returns an error message when it can't. */
    suspend fun setVeil(down: Boolean): String? {
        if (down && !_safe.value) return "Stop somewhere safe before lowering the Spectacles."
        _veil.value = down
        cases.veil = down
        cases.refresh()
        bump()
        return null
    }

    suspend fun setLens(id: String) {
        _lens.value = id
        cases.lens = id
        cases.refresh()
        bump()
    }

    private fun liftForSafety(reason: String) {
        if (_veil.value) { _veil.value = false; cases.veil = false; state.log.add(0, "$reason, so the Spectacles lifted") }
        if (state.fight != null) rules.interruptOnMove()
    }

    /** Every GPS fix: arrivals at bound places, and lifting everything once you walk on. */
    suspend fun onPosition(l: Location) {
        lastPosition = l
        if (!ready) return
        cases.onPosition(l)
        val at = safeAt
        if (_safe.value && at == null) safeAt = l
        if (_safe.value && at != null && at.distanceTo(l) > 25f) {
            _safe.value = false
            safeAt = null
            mutex.withLock { liftForSafety("You walked on"); save() }
            bump()
        }
    }

    // ------------------------------------------------------------ compass

    data class Reading(val placeName: String?, val distanceM: Int?, val bearingDeg: Int?, val anomaly: String?)

    /** Nearest public place you are not already at. Private and not-allowed places never show. */
    suspend fun compass(here: Location?): Reading {
        state.pending?.let { return Reading(null, 0, null, data.title(it.encounterId)) }
        val e = cases.engine ?: return Reading(null, null, null, null)
        here ?: return Reading(null, null, null, null)
        val locs = cases.placeLocations()
        val atNow = cases.here.value
        var best: Triple<String, Float, Float>? = null
        for ((placeId, loc) in locs) {
            val place = e.world.places[placeId] ?: continue
            if (place["private"].let { (it as? JsonPrimitive)?.booleanOrNull } == true || placeId in atNow || loc.isPrivate) continue
            val lat = loc.latitude ?: continue
            val lon = loc.longitude ?: continue
            val target = Location("sb").apply { latitude = lat; longitude = lon }
            val d = here.distanceTo(target)
            if (best == null || d < best.second) best = Triple(placeId, d, (here.bearingTo(target) + 360f) % 360f)
        }
        val b = best ?: return Reading(null, null, null, null)
        return Reading(e.placeName(b.first), (Math.round(b.second / 10f) * 10), Math.round(b.third), null)
    }

    // ------------------------------------------------------------ resets

    suspend fun reset(what: String) {
        when (what) {
            "gear" -> act { s.owned.clear(); s.spent = 0 }
            "combat" -> act { s.fight = null; s.tuning.clear(); s.bestiary.clear(); s.rewardIds.removeAll { it.startsWith("banish:") } }
            "commitment" -> act { s.commitmentM = null; s.paidWeeks.clear() }
            "league" -> act { s.leagueOn = false; s.leaguePassed.clear(); s.letters.clear() }
            "exploration" -> act { s.pending = null; s.bucketIndex = 0; s.bucketMm = 0 }
            "journal" -> act { s.notes.clear() }
            "distance" -> act { s.simMm = 0; s.simWeekMm.clear(); s.baselineRealM = null; s.exploredMm = 0; s.bonus = 0; s.rewardIds.clear() }
            "conversations" -> cases.resetParts { it.dialoguesDone.clear(); it.pendingDialogues.clear(); it.relationships.clear() }
            "puzzles" -> cases.resetParts { it.puzzlesSolved.clear(); it.pendingPuzzles.clear() }
            "objects" -> cases.resetParts {
                it.encounters.clear(); it.hotspots.clear(); it.evidence.clear(); it.letters.clear(); it.anomalies.clear()
                it.completions.clear(); it.lastCompleted.clear(); it.visits.clear(); it.journal.clear()
            }
            "all" -> {
                mutex.withLock { state = SandboxState(); save() }
                cases.restartCase()
            }
        }
        refresh()
    }

    // ------------------------------------------------------------ notifications

    private fun notify(text: String) {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("sandbox", "Sandbox", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            app, 1, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(app, "sandbox")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Mechanics Sandbox")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(900, n) }
    }
}
