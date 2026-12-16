package com.unquietmile.app.sandbox

import com.unquietmile.app.story.a
import com.unquietmile.app.story.b
import com.unquietmile.app.story.d
import com.unquietmile.app.story.i
import com.unquietmile.app.story.o
import com.unquietmile.app.story.objs
import com.unquietmile.app.story.s
import com.unquietmile.app.story.strs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The Mechanics Sandbox rules, ported from the browser engine (web/src/engine/mechanics.ts and
// exploration.ts) so both play the same. Pure Kotlin: no Android, so it is unit-tested directly.
// Rules that hold everywhere: distance only, never speed; resting or retreating never costs anything;
// fictional currency only; no randomness (everything is derived from the seed and the distance).

data class SbItem(val id: String, val name: String, val price: Int, val starter: Boolean, val description: String)
data class SbSpell(val id: String, val name: String)
data class SbCreature(val id: String, val name: String, val integrity: Int, val attack: Int, val weakness: String, val reward: Int, val description: String)
data class SbRival(val id: String, val name: String, val weeklyM: Int, val quips: List<String>)

/** sandbox.json: the shared sandbox data, identical to the browser companion's. */
class SandboxData(val json: JsonObject) {
    val world = json.s("world") ?: "world.sandbox"
    val explorePack = json.s("explorationPack") ?: "case.sandbox-explore"
    val spontaneous: List<String> = json.a("spontaneous").strs()
    val bucketM: Int = json.i("bucketM") ?: 250
    val cooldownH: Int = json.i("cooldownH") ?: 24
    val titles: Map<String, String> = json.o("titles")?.mapNotNull { (k, _) -> json.o("titles")?.s(k)?.let { k to it } }?.toMap() ?: emptyMap()
    val items = json.a("items").objs().map {
        SbItem(it.s("id") ?: "", it.s("name") ?: "", it.i("price") ?: 0, it.b("starter"), it.s("description") ?: "")
    }
    val spells = json.a("spells").objs().map { SbSpell(it.s("id") ?: "", it.s("name") ?: "") }
    val creatures = json.a("creatures").objs().map {
        SbCreature(it.s("id") ?: "", it.s("name") ?: "", it.i("integrity") ?: 10, it.i("attack") ?: 1, it.s("weakness") ?: "", it.i("reward") ?: 0, it.s("description") ?: "")
    }
    val rivals = json.o("league")?.a("rivals")?.objs()?.map {
        SbRival(it.s("id") ?: "", it.s("name") ?: "", it.i("weeklyM") ?: 0, it.a("quips").strs())
    } ?: emptyList()
    val combat: Map<String, Int> = json.o("combat")?.keys?.mapNotNull { k -> json.o("combat")?.i(k)?.let { k to it } }?.toMap() ?: emptyMap()
    val commitmentBonus = json.o("commitment")?.i("bonus") ?: 25
    val commitmentMinM = json.o("commitment")?.i("minM") ?: 500
    val commitmentMaxM = json.o("commitment")?.i("maxM") ?: 100_000

    fun item(id: String) = items.firstOrNull { it.id == id }
    fun creature(id: String) = creatures.firstOrNull { it.id == id }
    fun spell(id: String) = spells.firstOrNull { it.id == id }
    fun title(encounterId: String) = titles[encounterId] ?: encounterId
}

object Tuning {
    val DEFAULTS = linkedMapOf(
        "resolve" to 12, "strike" to 2, "spellHit" to 4, "spellMiss" to 1, "disruptor" to 4,
        "defendPct" to 50, "lanternPct" to 50, "banishAtPct" to 34, "attackPct" to 100,
    )
    val LIMITS = mapOf(
        "resolve" to (1 to 99), "strike" to (0 to 20), "spellHit" to (0 to 20), "spellMiss" to (0 to 20), "disruptor" to (0 to 20),
        "defendPct" to (0 to 100), "lanternPct" to (0 to 100), "banishAtPct" to (1 to 100), "attackPct" to (0 to 300),
    )
    val LABELS = mapOf(
        "resolve" to "Your resolve", "strike" to "Strike damage", "spellHit" to "Spell on weakness", "spellMiss" to "Other spells",
        "disruptor" to "Disruptor damage", "defendPct" to "Defend blocks %", "lanternPct" to "Lantern softens %",
        "banishAtPct" to "Banish below %", "attackPct" to "Creature attack %",
    )
}

@Serializable
data class Fight(
    val creatureId: String,
    var integrity: Int,
    val maxIntegrity: Int,
    var resolve: Int,
    val maxResolve: Int,
    var turn: Int = 0,
    var identified: Boolean = false,
    var defending: Boolean = false,
    var lanternLit: Boolean = false,
    var wardReady: Boolean = false,
    var disruptorCharges: Int = 0,
    /** True when started from developer controls. */
    val forced: Boolean = false,
)

@Serializable data class Pending(val encounterId: String, val bucket: Int, val forced: Boolean, val at: Long)
@Serializable data class RivalLetter(val rival: String, val week: String, val quip: Int, val at: Long, var read: Boolean = false)
@Serializable data class Note(val text: String, val at: Long, val kind: String = "observation")

/** Everything the sandbox remembers. Saved as JSON in the app's private storage. */
@Serializable
class SandboxState(
    var seed: Int = 1897,
    /** Real walking credited since the sandbox started, in millimetres (from the expedition tracker). */
    var realMm: Long = 0,
    /** Lifetime real distance when the sandbox was first opened; real walking before that doesn't count. */
    var baselineRealM: Double? = null,
    /** Developer-simulated distance, kept apart from real walking. */
    var simMm: Long = 0,
    val simWeekMm: MutableMap<String, Long> = mutableMapOf(),
    var bonus: Int = 0,
    var spent: Int = 0,
    val rewardIds: MutableSet<String> = mutableSetOf(),
    val owned: MutableSet<String> = mutableSetOf(),
    val tuning: MutableMap<String, Int> = mutableMapOf(),
    val bestiary: MutableSet<String> = mutableSetOf(),
    var fight: Fight? = null,
    var commitmentM: Int? = null,
    val paidWeeks: MutableSet<String> = mutableSetOf(),
    var leagueOn: Boolean = false,
    val leaguePassed: MutableSet<String> = mutableSetOf(),
    val letters: MutableList<RivalLetter> = mutableListOf(),
    var exploreOn: Boolean = true,
    var bucketIndex: Int = 0,
    var bucketMm: Long = 0,
    var pending: Pending? = null,
    /** Total credited (real + simulated) already fed to exploration. */
    var exploredMm: Long = 0,
    val notes: MutableList<Note> = mutableListOf(),
    val log: MutableList<String> = mutableListOf(),
    /** Set once anything developer-only changed this save. */
    var devSave: Boolean = false,
)

class SandboxError(message: String) : Exception(message)

sealed interface Move {
    data object Strike : Move
    data object Defend : Move
    data object Identify : Move
    data class Cast(val spell: String) : Move
    data class Use(val item: String) : Move
    data object Banish : Move
    data object Retreat : Move
}

/**
 * The rules. [still] says whether the player has confirmed a safe stop (the browser's stationary and
 * safe flags): buying, the compass and confrontations all need one, so nothing is done while walking.
 */
class SandboxRules(val data: SandboxData, val s: SandboxState) {
    var still = false
    var veil = false
    val events = mutableListOf<String>()

    private fun emit(text: String) {
        events += text
        s.log.add(0, text)
        while (s.log.size > 60) s.log.removeAt(s.log.size - 1)
    }

    // ------------------------------------------------------------ currency

    val totalMm: Long get() = s.realMm + s.simMm

    /** 100 sovereigns a mile, from distance only, plus one-off rewards, minus purchases. */
    fun sovereigns(caseCurrency: Int = 0): Int =
        (totalMm * 100 / MILE_MM).toInt() + s.bonus + caseCurrency - s.spent

    private fun award(rewardId: String, amount: Int) {
        if (!s.rewardIds.add(rewardId)) return
        s.bonus += amount
        emit("Reward: $amount sovereigns")
    }

    // ------------------------------------------------------------ equipment

    fun owned(): List<String> = (data.items.filter { it.starter }.map { it.id } + s.owned).distinct().sorted()

    fun buy(itemId: String, caseCurrency: Int = 0) {
        requireStill()
        val it = data.item(itemId) ?: throw SandboxError("Unknown item")
        if (itemId in owned()) throw SandboxError("You already have the ${it.name}.")
        if (sovereigns(caseCurrency) < it.price) throw SandboxError("Not enough sovereigns yet. Walk a little further.")
        s.spent += it.price
        s.owned += itemId
        emit("Bought the ${it.name} for ${it.price} sovereigns")
    }

    fun grant(itemId: String) {
        if (itemId == "all") { data.items.forEach { grant(it.id) }; return }
        val it = data.item(itemId) ?: throw SandboxError("Unknown item")
        if (s.owned.add(itemId)) { s.devSave = true; emit("Developer: granted the ${it.name}") }
    }

    // ------------------------------------------------------------ confrontations

    fun tuning(): Map<String, Int> = Tuning.DEFAULTS + data.combat + s.tuning

    private fun t(k: String) = tuning()[k] ?: Tuning.DEFAULTS[k] ?: 0

    fun startFight(creatureId: String, forced: Boolean) {
        requireStill()
        if (s.fight != null) throw SandboxError("A confrontation is already under way.")
        val c = data.creature(creatureId) ?: throw SandboxError("Unknown creature")
        val gear = owned()
        s.fight = Fight(
            creatureId = creatureId, integrity = c.integrity, maxIntegrity = c.integrity,
            resolve = t("resolve"), maxResolve = t("resolve"),
            identified = creatureId in s.bestiary,
            wardReady = "it.watch" in gear,
            disruptorCharges = if ("it.disruptor" in gear) 3 else 0,
            forced = forced,
        )
        if (forced) s.devSave = true
        emit("A ${c.name} confronts you")
    }

    fun banishThreshold(f: Fight): Int = ceil(f.maxIntegrity * t("banishAtPct") / 100.0).toInt()

    fun confront(mv: Move) {
        val f = s.fight ?: throw SandboxError("There is no confrontation.")
        requireStill()
        val c = data.creature(f.creatureId)!!
        f.defending = false
        when (mv) {
            Move.Retreat -> { emit("You step back. The ${c.name} lets you go. Nothing is lost."); s.fight = null; return }
            Move.Strike -> hit(f, t("strike"), "Your strike")
            Move.Defend -> { f.defending = true; emit("You brace yourself") }
            Move.Identify -> {
                if (!veil && "it.codex" !in owned()) throw SandboxError("Lower the Spectacles or carry the field codex to see what it fears.")
                if (f.identified) throw SandboxError("You already know what it fears.")
                f.identified = true
                emit("It fears the ${data.spell(c.weakness)?.name ?: c.weakness}")
            }
            is Move.Cast -> {
                val sp = data.spell(mv.spell) ?: throw SandboxError("Unknown spell")
                val ok = mv.spell == c.weakness
                hit(f, if (ok) t("spellHit") else t("spellMiss"), if (ok) "The ${sp.name} strikes true" else "The ${sp.name}")
            }
            is Move.Use -> {
                if (mv.item !in owned()) throw SandboxError("You don't carry that.")
                when (mv.item) {
                    "it.disruptor" -> {
                        if (f.disruptorCharges <= 0) throw SandboxError("The disruptor is spent.")
                        f.disruptorCharges -= 1
                        hit(f, t("disruptor"), "The disruptor")
                    }
                    "it.lantern" -> {
                        if (f.lanternLit) throw SandboxError("The lantern is already lit.")
                        f.lanternLit = true
                        emit("You light the lantern")
                    }
                    "it.codex" -> return confront(Move.Identify)
                    else -> throw SandboxError("That has no use here.")
                }
            }
            Move.Banish -> {
                val threshold = banishThreshold(f)
                if (f.integrity > threshold) throw SandboxError("Weaken it to $threshold first.")
                emit("The ${c.name} is banished")
                s.bestiary += f.creatureId
                award("banish:${f.creatureId}", c.reward)
                s.fight = null
                return
            }
        }
        f.turn += 1
        creatureTurn(f, c)
    }

    private fun hit(f: Fight, dmg: Int, how: String) {
        val d = max(0, min(f.integrity, dmg))
        f.integrity -= d
        emit("$how: $d (it has ${f.integrity} left)")
    }

    private fun creatureTurn(f: Fight, c: SbCreature) {
        if (f.integrity <= 0) { emit("The ${c.name} falters"); return }
        var dmg = c.attack * (t("attackPct") / 100.0)
        if (f.wardReady && dmg > 0) {
            f.wardReady = false
            emit("Your watch wards off the blow")
            return
        }
        if (f.defending) dmg *= 1 - t("defendPct") / 100.0
        if (f.lanternLit) dmg *= 1 - t("lanternPct") / 100.0
        val d = max(0, jsRound(dmg))
        f.resolve = max(0, f.resolve - d)
        emit("The ${c.name} strikes: $d (your resolve ${f.resolve})")
        if (f.resolve == 0) {
            emit("You withdraw to gather yourself. Nothing is lost; try again whenever you like.")
            s.fight = null
        }
    }

    /** Moving ends a confrontation the same way retreating does: no penalty. */
    fun interruptOnMove() {
        val f = s.fight ?: return
        emit("You moved, so the ${data.creature(f.creatureId)?.name ?: "creature"} fades. Nothing is lost.")
        s.fight = null
    }

    fun setTuning(key: String, value: Int?) {
        if (key == "reset") { s.tuning.clear(); emit("Combat balance reset"); return }
        val lim = Tuning.LIMITS[key] ?: throw SandboxError("Unknown setting")
        if (value == null) { s.tuning.remove(key); return }
        if (value < lim.first || value > lim.second) throw SandboxError("$key must be ${lim.first} to ${lim.second}")
        s.tuning[key] = value
        s.devSave = true
    }

    // ------------------------------------------------------------ commitments

    /** Your own weekly figure pays a bonus once per week. Missing it costs nothing. */
    fun setCommitment(weeklyM: Int?, weekMm: Long, now: ZonedDateTime) {
        if (weeklyM == null) { s.commitmentM = null; emit("Weekly commitment cleared"); return }
        if (weeklyM < data.commitmentMinM || weeklyM > data.commitmentMaxM) throw SandboxError("Choose ${data.commitmentMinM} m to ${data.commitmentMaxM / 1000} km")
        s.commitmentM = weeklyM
        emit("Weekly commitment set to ${"%.1f".format(weeklyM / 1000.0)} km")
        checkCommitment(weekMm, now)
    }

    fun checkCommitment(weekMm: Long, now: ZonedDateTime) {
        val c = s.commitmentM ?: return
        val wk = weekKey(now)
        if (wk in s.paidWeeks) return
        if (weekMm >= c * 1000L) {
            s.paidWeeks += wk
            s.bonus += data.commitmentBonus
            emit("Commitment met for the week of $wk: ${data.commitmentBonus} sovereigns")
        }
    }

    // ------------------------------------------------------------ rival league

    /** A rival's distance so far this week: their weekly figure spread evenly over the week. Never speed. */
    fun rivalWeekMm(r: SbRival, now: ZonedDateTime): Long {
        val monday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val dow = ChronoUnit.DAYS.between(monday, now.toLocalDate())
        val frac = min(1.0, (dow + (now.hour * 60 + now.minute) / 1440.0) / 7.0)
        return kotlin.math.floor(r.weeklyM * 1000.0 * frac).toLong()
    }

    fun setLeague(on: Boolean, weekMm: Long, now: ZonedDateTime) {
        s.leagueOn = on
        emit(if (on) "You joined the rival league" else "You left the rival league")
        if (on) checkLeague(weekMm, now)
    }

    /** A humorous letter from each rival you pass, once per rival per week. */
    fun checkLeague(weekMm: Long, now: ZonedDateTime) {
        if (!s.leagueOn) return
        val wk = weekKey(now)
        for (r in data.rivals) {
            val key = "${r.id}@$wk"
            if (key in s.leaguePassed) continue
            if (weekMm > rivalWeekMm(r, now) && weekMm > 0) {
                s.leaguePassed += key
                val quip = if (r.quips.isEmpty()) 0 else (sha256Hex(key).take(8).toLong(16) % r.quips.size).toInt()
                s.letters += RivalLetter(r.id, wk, quip, now.toInstant().toEpochMilli())
                emit("A letter from ${r.name}")
            }
        }
    }

    // ------------------------------------------------------------ free exploration

    /**
     * Credits distance to exploration. Each fresh bucket (250 m by default) may surface one anomaly,
     * only if none is waiting. The pick is SHA-256 of packVersion:seed:bucket, so it is repeatable.
     */
    fun explore(mm: Long, packVersion: String, now: Long, candidates: () -> List<String>) {
        if (!s.exploreOn || mm <= 0) return
        s.bucketMm += mm
        val bucket = data.bucketM * 1000L
        while (s.bucketMm >= bucket) {
            s.bucketMm -= bucket
            s.bucketIndex += 1
            if (s.pending != null) continue
            val c = candidates().sorted()
            if (c.isNotEmpty()) {
                val pick = c[(sha256U32("$packVersion:${s.seed}:${s.bucketIndex}") % c.size).toInt()]
                s.pending = Pending(pick, s.bucketIndex, false, now)
                emit("Something surfaced nearby: ${data.title(pick)}")
            }
        }
    }

    fun spawn(encounterId: String, now: Long) {
        s.pending = Pending(encounterId, s.bucketIndex, true, now)
        s.devSave = true
        emit("Developer: summoned ${data.title(encounterId)}")
    }

    fun onCooldown(lastCompleted: Long?, now: Long): Boolean =
        lastCompleted != null && now - lastCompleted < data.cooldownH * 3_600_000L

    // ------------------------------------------------------------ helpers

    private fun requireStill() {
        if (!still) throw SandboxError("Stop somewhere safe first, then tap \"I've stopped somewhere safe\".")
    }

    companion object {
        const val MILE_MM = 1_609_344L

        fun weekKey(now: ZonedDateTime): String =
            now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()

        fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        fun sha256U32(text: String): Long {
            val b = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            return ((b[0].toLong() and 0xff) shl 24) or ((b[1].toLong() and 0xff) shl 16) or
                ((b[2].toLong() and 0xff) shl 8) or (b[3].toLong() and 0xff)
        }

        /** JavaScript's Math.round (halves round up), so both engines agree. */
        fun jsRound(x: Double): Int = kotlin.math.floor(x + 0.5).toInt()
    }
}
