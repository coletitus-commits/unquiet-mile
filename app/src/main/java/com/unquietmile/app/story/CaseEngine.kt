package com.unquietmile.app.story

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** Facts about the outside world the engine needs when evaluating conditions. */
data class EngineEnv(
    val todayM: Double = 0.0,
    val weekM: Double = 0.0,
    val lifetimeM: Double = 0.0,
    val mode: String = "expedition",
    val intensity: String = "standard",
    val now: Long = System.currentTimeMillis(),
    val daylight: Boolean = true,
    val investigatorName: String = "Investigator",
    val investigatorAddress: String = "",
    /** Penumbral Spectacles lowered (Mechanics Sandbox). */
    val veil: Boolean = false,
    /** Current Spectacles lens id. */
    val lens: String = "observer",
)

sealed interface StoryEvent {
    data class Letter(val id: String) : StoryEvent
    data class Line(val id: String) : StoryEvent
    data class Evidence(val id: String) : StoryEvent
    data class PlaceRevealed(val place: String) : StoryEvent
    data class Dialogue(val id: String) : StoryEvent
    data class Puzzle(val id: String) : StoryEvent
    data class Anomaly(val id: String) : StoryEvent
    data object ConclusionOpened : StoryEvent
    data object CaseClosed : StoryEvent
}

/**
 * Runs a case package: evaluates conditions, fires chapters and beats, applies effects.
 * It never decides what kind of mystery this is; the package does.
 */
class CaseEngine(val case: CaseDef, val world: WorldDef, val state: CaseState, val progress: WorldProgress) {
    var env = EngineEnv()
    val events = mutableListOf<StoryEvent>()

    // ------------------------------------------------------------ derived values

    val caseM: Double get() = (env.lifetimeM - state.lifetimeAtStartM).coerceAtLeast(0.0)

    val caseDay: Int get() {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(state.startedAt).atZone(zone).toLocalDate()
        return ChronoUnit.DAYS.between(start, LocalDate.now(zone)).toInt() + 1
    }

    val closed: Boolean get() = state.verdict != null

    val title: String get() = when {
        state.reputation + progress.reputation >= 60 -> "Detective Inspector"
        state.reputation + progress.reputation >= 30 -> "Senior Investigator"
        state.reputation + progress.reputation >= 10 -> "Investigator"
        else -> "Inquiry Agent"
    }

    fun characterName(id: String?): String =
        id?.let { case.characters[it]?.s("name") ?: world.characters[it]?.s("name") } ?: "Unknown"

    fun placeName(id: String): String = world.places[id]?.s("name") ?: "an unnamed place"

    /** Text with intensity variant and placeholders applied. */
    fun text(el: JsonElement?): String {
        val raw = pickVariant(el, env.intensity) ?: return ""
        val miles = { m: Double -> "%.1f".format(m / 1609.344) }
        return raw
            .replace("{investigator.name}", env.investigatorName)
            .replace("{investigator.address}", env.investigatorAddress)
            .replace("{investigator.title}", title)
            .replace("{stats.today_miles}", miles(env.todayM))
            .replace("{stats.week_miles}", miles(env.weekM))
            .replace("{stats.case_miles}", miles(caseM))
            .replace("{stats.lifetime_miles}", miles(env.lifetimeM))
            .replace("{case.day}", caseDay.toString())
            .replace(Regex(" {2,}"), " ")
            .trim()
    }

    fun asset(el: JsonElement?): String? = pickVariant(el, env.intensity)

    fun lineText(id: String?) = id?.let { case.lines[it] }?.let { text(it["text"]) } ?: ""

    // ------------------------------------------------------------ conditions

    fun cond(c: JsonElement?): Boolean {
        val (k, v) = c.single() ?: return false
        val vo = v as? JsonObject
        return when (k) {
            "always" -> true
            "all" -> (v as? JsonArray)?.all { cond(it) } ?: false
            "any" -> (v as? JsonArray)?.any { cond(it) } ?: false
            "not" -> !cond(v)
            "flag" -> v.prim() in state.flags
            "worldFlag" -> v.prim() in progress.worldFlags
            "evidence" -> state.evidence.any { it.id == v.prim() }
            "proven" -> v.prim() in state.proven
            "claimed" -> v.prim().let { s -> s in state.proven || state.claims.any { it.statement == s } || s in state.anomalies }
            "beat" -> v.prim() in state.beats
            "chapter" -> v.prim() in state.chapters
            "puzzle" -> v.prim() in state.puzzlesSolved
            "encounter" -> v.prim() in state.encounters
            "distance" -> {
                val have = when (vo?.s("scope")) {
                    "today" -> env.todayM
                    "week" -> env.weekM
                    "lifetime" -> env.lifetimeM
                    else -> caseM
                }
                have >= (vo?.d("atLeastM") ?: 0.0)
            }
            "visits" -> {
                val n = state.visits[vo?.s("place")]?.count ?: 0
                n >= (vo?.i("atLeast") ?: 0) && n <= (vo?.i("atMost") ?: Int.MAX_VALUE)
            }
            "daysSinceVisit" -> {
                val last = state.visits[vo?.s("place")]?.lastAt ?: return false
                if (last == 0L) return false
                val days = ((env.now - last) / 86_400_000L).toInt()
                days >= (vo?.i("atLeast") ?: 0) && days <= (vo?.i("atMost") ?: Int.MAX_VALUE)
            }
            "caseDay" -> caseDay >= (vo?.i("atLeast") ?: 1) && caseDay <= (vo?.i("atMost") ?: Int.MAX_VALUE)
            "mode" -> v.prim() == env.mode
            "intensity" -> INTENSITIES.indexOf(env.intensity) >= INTENSITIES.indexOf(vo?.s("atLeast") ?: "gentle")
            "caseCompleted" -> v.prim() in progress.completedCases
            "relationship" -> {
                val ch = vo?.s("character") ?: return false
                val n = (state.relationships[ch] ?: 0) + (progress.relationships[ch] ?: 0)
                n >= (vo?.i("atLeast") ?: Int.MIN_VALUE) && n <= (vo?.i("atMost") ?: Int.MAX_VALUE)
            }
            "veil" -> ((v as? JsonPrimitive)?.booleanOrNull ?: true) == env.veil
            "lens" -> env.veil && v.prim() == env.lens
            "daylight" -> ((v as? JsonPrimitive)?.booleanOrNull ?: true) == env.daylight
            "chance" -> {
                val p = (v as? JsonPrimitive)?.doubleOrNull ?: 0.0
                val key = "$c@${state.visits.values.sumOf { it.count }}"
                state.chanceRolls.getOrPut(key) { Random.nextDouble() < p }
            }
            else -> false
        }
    }

    // ------------------------------------------------------------ effects

    fun apply(effects: JsonElement?) {
        val list = effects as? JsonArray ?: return
        for (e in list) applyOne(e)
    }

    private fun applyOne(e: JsonElement) {
        val (k, v) = e.single() ?: return
        val vo = v as? JsonObject
        val now = env.now
        when (k) {
            "setFlag" -> v.prim()?.let { state.flags += it }
            "clearFlag" -> v.prim()?.let { state.flags -= it }
            "giveEvidence" -> v.prim()?.let { id ->
                if (state.evidence.none { it.id == id }) {
                    state.evidence += Found(id, now); events += StoryEvent.Evidence(id)
                }
            }
            "assert" -> {
                val st = vo?.s("statement") ?: return
                val by = vo?.s("by") ?: return
                if (state.claims.none { it.statement == st && it.by == by }) state.claims += Claim(st, by, now)
            }
            "prove" -> v.prim()?.let { state.proven += it }
            "pinHypothesis" -> v.prim()?.let { state.hypotheses += it }
            "revealAnomaly" -> v.prim()?.let { if (state.anomalies.add(it)) events += StoryEvent.Anomaly(it) }
            "playLine" -> v.prim()?.let { playLine(it) }
            "sendLetter" -> v.prim()?.let { sendLetter(it) }
            "startDialogue" -> v.prim()?.let { id ->
                val d = case.dialogues[id] ?: return
                if (id in state.dialoguesDone || id in state.pendingDialogues) return
                if (env.mode == "detective") {
                    state.pendingDialogues += id; events += StoryEvent.Dialogue(id)
                } else {
                    autoResolveDialogue(id, d)
                }
            }
            "offerPuzzle" -> v.prim()?.let { id ->
                val p = case.puzzles[id] ?: return
                if (id in state.puzzlesSolved || id in state.pendingPuzzles) return
                if (env.mode == "detective") {
                    state.pendingPuzzles += id; events += StoryEvent.Puzzle(id)
                } else {
                    autoResolvePuzzle(id, p)
                }
            }
            "completeBeat" -> v.prim()?.let { state.beats += it }
            "setPlaceState" -> {
                val place = vo?.s("place") ?: return
                val st = vo?.s("state") ?: return
                state.placeStates[place] = st
            }
            "revealPlace" -> {
                val place = vo?.s("place") ?: return
                if (!state.reveals.containsKey(place)) events += StoryEvent.PlaceRevealed(place)
                state.reveals[place] = Reveal(place, vo?.s("method") ?: "marker", vo?.i("searchRadiusM"), vo?.get("hint"), vo?.s("image"), now)
            }
            "relationship" -> {
                val ch = vo?.s("character") ?: return
                state.relationships[ch] = (state.relationships[ch] ?: 0) + (vo?.i("delta") ?: 0)
            }
            "reputation" -> state.reputation += (v as? JsonPrimitive)?.intOrNull ?: 0
            "currency" -> state.currency += (v as? JsonPrimitive)?.intOrNull ?: 0
            "commendation" -> v.prim()?.let { state.commendations += it }
            "openConclusion" -> openConclusion()
        }
    }

    private fun playLine(id: String) {
        if (!case.lines.containsKey(id)) return
        state.journal += Heard(id, env.now)
        events += StoryEvent.Line(id)
    }

    private fun sendLetter(id: String) {
        val l = case.letters[id] ?: return
        if (state.letters.any { it.id == id }) return
        state.letters += Received(id, env.now)
        events += StoryEvent.Letter(id)
        apply(l["effects"])
    }

    private fun openConclusion() {
        if (state.conclusionOpen) return
        state.conclusionOpen = true
        events += StoryEvent.ConclusionOpened
        case.conclusion?.s("intro")?.let { playLine(it) }
    }

    // ------------------------------------------------------------ the loop

    /** Fires everything whose conditions now hold, until nothing changes. */
    fun tick() {
        if (closed) return
        repeat(200) {
            var changed = false
            for (ch in case.chapters) {
                val id = ch.s("id") ?: continue
                if (id !in state.chapters && cond(ch["unlock"])) { state.chapters += id; changed = true }
            }
            for (b in case.beats) {
                val id = b.s("id") ?: continue
                if (id in state.beats || b.s("chapter") !in state.chapters) continue
                if (cond(b["unlock"])) { state.beats += id; apply(b["effects"]); changed = true }
            }
            for (p in case.proofs) {
                val st = p.s("statement") ?: continue
                if (st !in state.proven && cond(p["when"])) { state.proven += st; changed = true }
            }
            for (r in case.rivals) for (stage in r.a("stages").objs()) {
                val id = stage.s("id") ?: continue
                if (id in state.rivalStages || !cond(stage["when"])) continue
                state.rivalStages += id
                stage.s("letter")?.let { sendLetter(it) }
                stage.s("line")?.let { playLine(it) }
                changed = true
            }
            case.conclusion?.let { c ->
                if (!state.conclusionOpen && c["available"] != null && cond(c["available"])) { openConclusion(); changed = true }
            }
            for (l in case.ambientLines) {
                val id = l.s("id") ?: continue
                if (state.journal.none { it.id == id } && cond(l["when"])) { playLine(id); changed = true }
            }
            if (!changed) return
        }
    }

    // ------------------------------------------------------------ places and encounters

    /** The place's current look: an explicit setPlaceState wins, then the highest-priority matching state. */
    fun placeState(place: String): JsonObject? {
        state.placeStates[place]?.let { id -> case.placeStates.firstOrNull { it.s("id") == id }?.let { return it } }
        return case.placeStates.filter { it.s("place") == place && cond(it["when"]) }.maxByOrNull { it.i("priority") ?: 0 }
    }

    fun encountersAt(place: String): List<JsonObject> = case.encounters.filter { en ->
        en.s("place") == place && encounterOpen(en) && cond(en["when"])
    }

    fun encounterOpen(en: JsonObject): Boolean {
        val once = (en["once"] as? JsonPrimitive)?.booleanOrNull ?: true
        return !(once && en.s("id") in state.encounters)
    }

    /** Encounters the player can resolve from afar ("the archive sends a sketch"). */
    fun remoteOptions(): List<JsonObject> = case.encounters.filter { en ->
        val remote = en.o("remote") ?: return@filter false
        encounterOpen(en) && cond(remote["when"]) && (cond(en["when"]) || state.reveals.containsKey(en.s("place")))
    }

    fun recordVisit(place: String) {
        val v = state.visits.getOrPut(place) { Visit() }
        v.count += 1
        v.lastAt = env.now
        tick()
    }

    fun completeEncounter(id: String, remote: Boolean) {
        val en = case.encountersById[id] ?: return
        val repeat = id in state.encounters
        state.encounters += id
        state.completions[id] = (state.completions[id] ?: 0) + 1
        state.lastCompleted[id] = env.now
        if (remote) {
            en.o("remote")?.let { r -> r.s("line")?.let { playLine(it) }; r.s("letter")?.let { sendLetter(it) } }
        } else {
            (en.o("presentation")?.s("line"))?.let { playLine(it) }
        }
        // A repeatable encounter never pays currency twice.
        val effects = en["onComplete"]
        apply(if (repeat && effects is JsonArray) JsonArray(effects.filter { it.single()?.first != "currency" }) else effects)
        tick()
    }

    fun tapHotspot(encounterId: String, index: Int, hotspot: JsonObject) {
        val key = "$encounterId#$index"
        if (!state.hotspots.add(key)) return
        apply(hotspot["effects"])
        tick()
    }

    // ------------------------------------------------------------ dialogues and puzzles

    private fun autoResolveDialogue(id: String, d: JsonObject) {
        state.dialoguesDone += id
        state.pendingDialogues -= id
        d.o("autoResolve")?.let { ar -> ar.s("recap")?.let { playLine(it) }; apply(ar["effects"]) }
    }

    fun skipDialogue(id: String) {
        case.dialogues[id]?.let { autoResolveDialogue(id, it) }
        tick()
    }

    fun dialogueNode(dialogueId: String, nodeId: String): JsonObject? =
        case.dialogues[dialogueId]?.a("nodes")?.objs()?.firstOrNull { it.s("id") == nodeId }

    fun enterNode(node: JsonObject) {
        node.s("line")?.let { state.journal += Heard(it, env.now) }
        apply(node["effects"])
    }

    fun choices(node: JsonObject): List<JsonObject> =
        node.a("choices").objs().filter { it["when"] == null || cond(it["when"]) }

    fun finishDialogue(id: String) {
        state.dialoguesDone += id
        state.pendingDialogues -= id
        tick()
    }

    private fun autoResolvePuzzle(id: String, p: JsonObject) {
        state.puzzlesSolved += id
        state.pendingPuzzles -= id
        p.o("autoResolve")?.let { ar -> ar.s("recap")?.let { playLine(it) }; apply(ar["effects"]) }
    }

    fun giveUpPuzzle(id: String) {
        case.puzzles[id]?.let { autoResolvePuzzle(id, it) }
        tick()
    }

    /** Returns true if solved. [answer] is text, a number, an option index, or comma-separated indexes. */
    fun tryPuzzle(id: String, answer: String): Boolean {
        val p = case.puzzles[id] ?: return false
        val expected = p["answer"]
        val ok = when (p.s("type")) {
            "number" -> {
                val want = (expected as? JsonPrimitive)?.doubleOrNull ?: expected.prim()?.toDoubleOrNull()
                val got = answer.trim().replace(",", "").toDoubleOrNull()
                want != null && got != null && kotlin.math.abs(want - got) < 1e-6
            }
            "choice" -> (expected as? JsonPrimitive)?.intOrNull?.toString() == answer.trim()
            "order" -> (expected as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.joinToString(",") == answer.replace(" ", "")
            else -> norm(expected.prim() ?: "") == norm(answer)
        }
        if (ok) {
            state.puzzlesSolved += id
            state.pendingPuzzles -= id
            apply(p["onSolve"])
            tick()
        }
        return ok
    }

    private fun norm(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

    // ------------------------------------------------------------ the final theory

    fun visibleAnswers(q: JsonObject): List<JsonObject> =
        q.a("answers").objs().filter { it["visibleWhen"] == null || cond(it["visibleWhen"]) }

    /** Submits the player's theory. Returns null if more evidence must be cited. */
    fun submitTheory(answers: Map<String, String>, cited: List<String>): String? {
        val c = case.conclusion ?: return null
        val minimum = c.i("minimumCitations") ?: 0
        if (cited.size < minimum) return null
        val outcome = c.a("outcomes").objs().firstOrNull { o ->
            val match = o.o("match") ?: JsonObject(emptyMap())
            val answersOk = match.all { (q, accepted) -> answers[q] in (accepted as? JsonArray)?.strs().orEmpty() }
            val citedOk = o.a("requireCited").strs().all { it in cited }
            answersOk && citedOk
        } ?: return null
        apply(outcome["effects"])
        c.a("lingering").strs().forEach { state.anomalies += it }
        c.s("epilogue")?.let { playLine(it) }
        val id = outcome.s("id") ?: "outcome"
        state.verdict = Verdict(id, answers, cited, env.now)
        closeCase()
        events += StoryEvent.CaseClosed
        return id
    }

    private fun closeCase() {
        progress.completedCases += case.id
        case.exports?.let { ex ->
            for (wf in ex.a("worldFlags").objs()) {
                val id = wf.s("id") ?: continue
                if (cond(wf["when"])) progress.worldFlags += id
            }
            if (ex.b("relationships")) {
                state.relationships.filterKeys { it.startsWith("c.") }.forEach { (k, d) ->
                    progress.relationships[k] = (progress.relationships[k] ?: 0) + d
                }
            }
        }
        for (ps in case.placeStates) {
            if (ps.b("persist") && cond(ps["when"])) {
                val place = ps.s("place") ?: continue
                progress.persistentPlaceStates[place] = ps.s("id") ?: continue
            }
        }
        state.evidence.forEach { f ->
            if (case.evidence[f.id]?.b("archival") == true) progress.archive += "${case.id}/${f.id}"
        }
        progress.reputation += state.reputation
        progress.currency += state.currency
        progress.commendations += state.commendations
    }
}
