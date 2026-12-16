package com.unquietmile.app.story

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable data class Visit(var count: Int = 0, var lastAt: Long = 0)
@Serializable data class Claim(val statement: String, val by: String, val at: Long)
@Serializable data class Received(val id: String, val at: Long, var read: Boolean = false)
@Serializable data class Heard(val id: String, val at: Long)
@Serializable data class Found(val id: String, val at: Long)
@Serializable data class Reveal(
    val place: String,
    val method: String,
    val searchRadiusM: Int? = null,
    val hint: JsonElement? = null,
    val image: String? = null,
    val at: Long = 0,
)
@Serializable data class Verdict(val outcome: String, val answers: Map<String, String>, val cited: List<String>, val at: Long)

/** Everything the player has done in one case. Saved as JSON after every change. */
@Serializable
class CaseState(
    val caseId: String,
    val worldId: String,
    val startedAt: Long,
    val lifetimeAtStartM: Double,
    val flags: MutableSet<String> = mutableSetOf(),
    val evidence: MutableList<Found> = mutableListOf(),
    val proven: MutableSet<String> = mutableSetOf(),
    val claims: MutableList<Claim> = mutableListOf(),
    val hypotheses: MutableSet<String> = mutableSetOf(),
    val anomalies: MutableSet<String> = mutableSetOf(),
    val chapters: MutableSet<String> = mutableSetOf(),
    val beats: MutableSet<String> = mutableSetOf(),
    val puzzlesSolved: MutableSet<String> = mutableSetOf(),
    val pendingPuzzles: MutableList<String> = mutableListOf(),
    val dialoguesDone: MutableSet<String> = mutableSetOf(),
    val pendingDialogues: MutableList<String> = mutableListOf(),
    val encounters: MutableSet<String> = mutableSetOf(),
    val hotspots: MutableSet<String> = mutableSetOf(),
    val visits: MutableMap<String, Visit> = mutableMapOf(),
    val letters: MutableList<Received> = mutableListOf(),
    val journal: MutableList<Heard> = mutableListOf(),
    val placeStates: MutableMap<String, String> = mutableMapOf(),
    val reveals: MutableMap<String, Reveal> = mutableMapOf(),
    val relationships: MutableMap<String, Int> = mutableMapOf(),
    val rivalStages: MutableList<String> = mutableListOf(),
    val chanceRolls: MutableMap<String, Boolean> = mutableMapOf(),
    val commendations: MutableSet<String> = mutableSetOf(),
    var reputation: Int = 0,
    var currency: Int = 0,
    /** How many times each encounter was completed, and when last (repeatable sandbox encounters). */
    val completions: MutableMap<String, Int> = mutableMapOf(),
    val lastCompleted: MutableMap<String, Long> = mutableMapOf(),
    var conclusionOpen: Boolean = false,
    var verdict: Verdict? = null,
)

/** Progress that outlives a single case. */
@Serializable
class WorldProgress(
    val worldFlags: MutableSet<String> = mutableSetOf(),
    val completedCases: MutableSet<String> = mutableSetOf(),
    val relationships: MutableMap<String, Int> = mutableMapOf(),
    val commendations: MutableSet<String> = mutableSetOf(),
    val archive: MutableList<String> = mutableListOf(),
    val persistentPlaceStates: MutableMap<String, String> = mutableMapOf(),
    var reputation: Int = 0,
    var currency: Int = 0,
    var activeCase: String? = null,
    /** Place id -> Location Creator id, for world places the pack left unbound. */
    val bindings: MutableMap<String, String> = mutableMapOf(),
)
