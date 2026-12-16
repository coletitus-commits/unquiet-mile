package com.unquietmile.app.field

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Is the player standing still? Fed with the phone's tracked position (metres) and time
 * (seconds). Looks only at sideways movement, so turning on the spot or lifting the phone
 * never counts as walking. Uses a two-second window with hysteresis so one jittery frame
 * cannot flip it, and ignores the sudden jumps tracking makes when it relocalises.
 */
class MotionGuard(
    private val walkSpeed: Float = 0.55f,
    private val stillSpeed: Float = 0.25f,
    private val window: Float = 2.0f,
    private val sustain: Float = 1.0f,
) {
    enum class State { UNKNOWN, STILL, WALKING }

    private data class Sample(val t: Float, val x: Float, val z: Float)
    private val samples = ArrayDeque<Sample>()
    var state = State.UNKNOWN; private set
    var speed = 0f; private set
    private var pendingSince = -1f
    private var lastT = -1f
    private var shiftX = 0f
    private var shiftZ = 0f

    fun reset() { samples.clear(); state = State.UNKNOWN; speed = 0f; pendingSince = -1f; lastT = -1f; shiftX = 0f; shiftZ = 0f }

    fun feed(t: Float, pos: Vec3): State {
        var x = pos.x - shiftX
        var z = pos.z - shiftZ
        samples.lastOrNull()?.let { last ->
            val dt = t - last.t
            val jump = kotlin.math.hypot(x - last.x, z - last.z)
            // A metre and a half in a fifth of a second is tracking snapping, not feet.
            if (dt < 0.2f && jump > 1.5f) {
                shiftX += x - last.x; shiftZ += z - last.z
                x = last.x; z = last.z
            }
        }
        samples.addLast(Sample(t, x, z))
        while (samples.size > 2 && t - samples.first().t > window) samples.removeFirst()
        val first = samples.first()
        val span = t - first.t
        if (span < window * 0.5f) return state
        speed = kotlin.math.hypot(x - first.x, z - first.z) / span
        val wants = when {
            speed > walkSpeed -> State.WALKING
            speed < stillSpeed -> State.STILL
            else -> state
        }
        if (wants == state) { pendingSince = -1f; return state }
        if (state == State.UNKNOWN && wants == State.STILL) { state = wants; return state }
        if (pendingSince < 0f) pendingSince = t
        if (t - pendingSince >= sustain) { state = wants; pendingSince = -1f }
        lastT = t
        return state
    }
}

class DialogueLine(val speaker: String, val text: String, val choices: List<Pair<String, String?>>)

/** Test conversations: flavour only, no case content. Real lines come from story packages. */
object TestDialogue {
    private val ghost = mapOf(
        "start" to DialogueLine("Spectre", "You can see me. Few do, these days. (test dialogue)", listOf(
            "Who are you?" to "who", "Why are you here?" to "why", "Leave it be." to null)),
        "who" to DialogueLine("Spectre", "A name was taken from me a long while ago. I answer to the cold now.", listOf(
            "Can I help?" to "help", "Goodbye." to null)),
        "why" to DialogueLine("Spectre", "Something was left undone on this ground. I keep watch until it is.", listOf(
            "Can I help?" to "help", "Goodbye." to null)),
        "help" to DialogueLine("Spectre", "Light the lantern near the marks on the ground. Then we shall see. (test hint)", listOf(
            "I will." to null)),
    )
    private val gargoyle = mapOf(
        "start" to DialogueLine("Gargoyle", "Stone does not chatter. Stone watches. What do you want? (test dialogue)", listOf(
            "What have you seen?" to "seen", "Are you guarding something?" to "guard", "Nothing." to null)),
        "seen" to DialogueLine("Gargoyle", "Feet. Weather. Lanterns. The arch over there, when it opens. Not often.", listOf(
            "How does it open?" to "open", "Thank you." to null)),
        "guard" to DialogueLine("Gargoyle", "Everything I can see. Which is a great deal more than you can.", listOf(
            "Fair enough." to null)),
        "open" to DialogueLine("Gargoyle", "It answers to the right note. You carry a fork, do you not?", listOf(
            "I do." to null)),
    )
    fun treeFor(kind: Kind): Map<String, DialogueLine>? = when (kind) {
        Kind.GHOST -> ghost
        Kind.GARGOYLE -> gargoyle
        else -> null
    }
}

private val artifactNames = listOf(
    "Brass orrery fragment", "Silvered key", "Locket with a glass eye", "Tarnished compass needle",
    "Wax-sealed vial", "Bone whistle", "Cracked monocle",
)

/**
 * All of the Field's live state and rules. The AR layer calls [tick] once per frame after
 * setting each entity's [Entity.home] (from its anchor) and [Entity.lit] (from the lantern
 * beam), then draws what [renderParams] says. Not thread-safe: callers hold the lock.
 */
class FieldWorld(initialSatchel: List<String> = emptyList(), seed: Long = System.nanoTime()) {
    private val rnd = Random(seed)
    private var nextId = 1
    val entities = mutableListOf<Entity>()
    val log = ArrayDeque<String>()
    val satchel = initialSatchel.toMutableList()
    val spawnRequests = mutableListOf<SpawnRequest>()
    val sounds = mutableListOf<Sfx>()
    val motion = MotionGuard()
    val effects = mutableMapOf<Effect, Float>()

    var time = 0f; private set
    var veilOn = false; private set
    /** 0 ordinary reality .. 1 fully in the Veil. Animates over about a second. */
    var veil = 0f; private set
    var lantern = false; private set
    var tool = Tool.NONE
    /** Bumped whenever walking ends an interaction, so the screen can close sheets. */
    var interruptions = 0; private set
    var lastNotice: String? = null; private set
    var noticeSerial = 0; private set
    private var camera = Vec3.ZERO
    private var forward = Vec3(0f, 0f, -1f)

    val walking get() = motion.state == MotionGuard.State.WALKING
    val still get() = motion.state == MotionGuard.State.STILL

    fun notice(text: String) { lastNotice = text; noticeSerial++; note(text) }
    fun note(text: String) { log.addFirst(text); while (log.size > 60) log.removeLast() }

    /** Put on or take off the Spectacles. Returns why not, if refused. */
    fun setVeil(on: Boolean): String? {
        if (on == veilOn) return null
        if (on && !still) return if (walking) "Stop walking first. The Spectacles only go on when you are standing still somewhere safe."
        else "Hold still a moment while the Spectacles settle."
        veilOn = on
        if (!on) lantern = false
        sounds += if (on) Sfx.WHOOSH else Sfx.PAGE
        note(if (on) "Spectacles on. The Veil." else "Spectacles off. Ordinary reality.")
        return null
    }

    fun setLantern(on: Boolean): String? {
        if (on == lantern) return null
        if (on && !veilOn) return "The lantern only matters in the Veil. Put the Spectacles on first."
        lantern = on
        sounds += if (on) Sfx.THUD else Sfx.PAGE
        return null
    }

    fun add(kind: Kind, at: Vec3, yaw: Float): Entity {
        val e = Entity(nextId++, kind, at, yaw)
        entities += e
        return e
    }

    fun remove(id: Int) { entities.firstOrNull { it.id == id }?.removed = true }
    fun clear() { entities.forEach { it.removed = true } }
    fun trigger(effect: Effect) {
        effects[effect] = effect.seconds
        if (effect == Effect.WHISPERS) sounds += Sfx.HUM
    }

    /** 0..1 envelope for an effect: quick rise, slow fall. */
    fun effectLevel(effect: Effect): Float {
        val rem = effects[effect] ?: return 0f
        val elapsed = effect.seconds - rem
        return min(1f, min(elapsed / 0.6f, rem / 1.8f)).coerceIn(0f, 1f)
    }

    /** Lantern brightness wobble, 0.75..1.05; gutters harder under [Effect.FLICKER]. */
    fun lanternFlicker(): Float {
        val t = time
        val base = 0.93f + 0.04f * sin(t * 7.1f) + 0.03f * sin(t * 13.7f + 1.3f) + 0.02f * sin(t * 23.3f)
        val g = effectLevel(Effect.FLICKER)
        val gutter = if (g > 0f) g * (0.25f * max(0f, sin(t * 31f) * sin(t * 4.3f))) else 0f
        return (base - gutter).coerceIn(0.5f, 1.05f)
    }

    fun tick(dt: Float, cameraPos: Vec3, cameraForward: Vec3) {
        val step = dt.coerceIn(0f, 0.1f)
        time += step
        camera = cameraPos
        forward = cameraForward
        val before = motion.state
        motion.feed(time, cameraPos)
        if (motion.state == MotionGuard.State.WALKING && before != MotionGuard.State.WALKING) {
            if (veilOn || lantern) {
                veilOn = false; lantern = false
                sounds += Sfx.PAGE
            }
            interruptions++
            notice("You're on the move, so the Veil lifts. Stop somewhere safe to look again.")
        }
        val target = if (veilOn) 1f else 0f
        veil += (target - veil).coerceIn(-step / 0.9f, step / 1.2f)

        effects.entries.removeAll { (_, v) -> v <= 0f }
        for (k in effects.keys.toList()) effects[k] = effects.getValue(k) - step

        entities.removeAll { (it.removed || it.collected) && it.form <= 0.01f }
        val spawned = mutableListOf<SpawnRequest>()
        for (e in entities) updateEntity(e, step, spawned)
        spawnRequests += spawned
    }

    private fun updateEntity(e: Entity, dt: Float, spawned: MutableList<SpawnRequest>) {
        if (!e.frozen) e.age += dt
        e.dispersedFor = max(0f, e.dispersedFor - dt)
        e.frozenFor = max(0f, e.frozenFor - dt)
        val gone = e.removed || e.collected || e.dispersedFor > 0f || (e.fledFor > 1.4f)
        val formTarget = if (gone) 0f else 1f
        e.form += (formTarget - e.form).coerceIn(-dt * 1.6f, dt * 0.9f)

        val inLight = lantern && veil > 0.5f && e.lit > 0.45f
        e.litTime = if (inLight) e.litTime + dt else max(0f, e.litTime - dt * 0.5f)
        if (!e.revealed && e.litTime > 0.6f) {
            e.revealed = true
            sounds += Sfx.CHIME
            notice("Found in the lantern light: ${e.kind.title.lowercase()}.")
        }
        if (e.frozen) return

        when (e.kind) {
            Kind.GHOST -> {
                e.agitation += ((if (inLight) 1f else 0f) - e.agitation) * min(1f, dt * 2f)
                val away = (e.home - camera).flat().normalized()
                val want = if (inLight) away * 1.3f else Vec3.ZERO
                e.offset = approach(e.offset, want, if (inLight) 0.8f else 0.35f, dt)
            }
            Kind.EYES -> {
                if (e.fledFor > 0f) {
                    val wasHidden = e.fledFor > 1.4f
                    e.fledFor = max(0f, e.fledFor - dt)
                    if (wasHidden && e.fledFor <= 1.4f) {
                        val a = rnd.nextFloat() * 2f * PI.toFloat()
                        val r = 1.2f + rnd.nextFloat() * 1.2f
                        e.offset = Vec3(cos(a) * r, rnd.nextFloat() * 0.6f - 0.3f, sin(a) * r)
                    }
                } else if (inLight && e.form > 0.8f) {
                    e.fledFor = 3.2f
                    sounds += Sfx.WHOOSH
                    note("The eyes blink out of the light.")
                }
            }
            Kind.MOTH -> {
                val want = if (lantern && veil > 0.5f) {
                    val d = (e.home - camera).length().coerceIn(1.0f, 2.5f)
                    (camera + forward.normalized() * d) - e.home - Vec3(0f, e.kind.hover, 0f)
                } else Vec3.ZERO
                e.offset = approach(e.offset, want, if (lantern) 0.7f else 0.3f, dt)
            }
            Kind.WISP -> e.offset = Vec3(sin(e.age * 0.4f) * 0.6f, sin(e.age * 0.9f) * 0.15f, cos(e.age * 0.4f) * 0.6f)
            Kind.GARGOYLE -> {
                val wake = if (inLight) 1f else 0f
                e.agitation = max(wake, e.agitation - dt * 0.2f)
            }
            Kind.DOORWAY -> if (e.activated && e.open < 1f) {
                e.open = min(1f, e.open + dt * 0.35f)
                if (e.open >= 1f) {
                    val out = Vec3(sin(e.yaw), 0f, cos(e.yaw))
                    spawned += SpawnRequest(Kind.ARTIFACT, e.home + out * 0.9f, e.yaw)
                    sounds += Sfx.CHIME
                    notice("Something drifts out through the open arch.")
                }
            }
            Kind.ARTIFACT, Kind.SYMBOL -> Unit
        }
    }

    private fun approach(from: Vec3, to: Vec3, speed: Float, dt: Float): Vec3 {
        val d = to - from
        val l = d.length()
        val s = speed * dt
        return if (l <= s) to else from + d * (s / l)
    }

    fun actionsFor(e: Entity): List<Action> = buildList {
        add(Action.EXAMINE)
        if (TestDialogue.treeFor(e.kind) != null) add(Action.SPEAK)
        if (e.kind == Kind.ARTIFACT) add(Action.COLLECT)
        if (e.kind == Kind.SYMBOL) add(Action.REVEAL)
        if (e.kind == Kind.DOORWAY || e.kind == Kind.SYMBOL) add(Action.ACTIVATE)
        if (tool != Tool.NONE) add(Action.USE_TOOL)
    }

    /** Can the player interact with this right now? */
    fun interactable(e: Entity) = veil > 0.85f && e.form > 0.5f && e.revealed && !e.removed && !e.collected

    fun perform(e: Entity, action: Action): Outcome {
        if (!veilOn) return Outcome("It's gone. You need the Spectacles on to see it.")
        val out = when (action) {
            Action.EXAMINE -> examine(e, deep = tool == Tool.MAGNIFIER)
            Action.SPEAK -> speak(e)
            Action.COLLECT -> collect(e)
            Action.REVEAL -> read(e)
            Action.ACTIVATE -> activate(e)
            Action.USE_TOOL -> useTool(e)
        }
        if (out.sfx != Sfx.NONE) sounds += out.sfx
        note(out.text)
        return out
    }

    private fun examine(e: Entity, deep: Boolean): Outcome {
        val state = when {
            e.frozen -> " It hangs perfectly still, caught between one second and the next."
            e.kind == Kind.GHOST && e.agitation > 0.4f -> " It shrinks from the lantern light."
            e.kind == Kind.GARGOYLE && e.agitation > 0.4f -> " Its eyes are lit from inside."
            e.kind == Kind.DOORWAY && e.open > 0.05f -> " The space inside the arch is turning like water."
            e.kind == Kind.SYMBOL && e.activated -> " The marks are burning steadily now."
            else -> ""
        }
        val extra = if (!deep) "" else " Through the magnifier: " + when (e.kind) {
            Kind.GHOST -> "the edges of it are made of tiny falling flakes, like ash rising the wrong way."
            Kind.DOORWAY -> "a hairline groove runs round the arch, tuned like a bell."
            Kind.ARTIFACT -> "fine engraving, too small to read, and a maker's mark worn away."
            Kind.GARGOYLE -> "the stone is warm, and there are claw marks on its own plinth."
            Kind.SYMBOL -> "the lines are not burned in. They are burned out of the light around them."
            Kind.EYES -> "there is nothing behind them at all."
            Kind.MOTH -> "its wings are printed with tiny clock faces."
            Kind.WISP -> "a cold spark with a slow pulse, like breathing."
        }
        return Outcome(e.kind.blurb + state + extra, Sfx.PAGE)
    }

    private fun speak(e: Entity): Outcome {
        if (TestDialogue.treeFor(e.kind) == null) return Outcome("It has nothing to say.")
        if (e.kind == Kind.GARGOYLE && e.agitation < 0.3f) {
            return Outcome("Only stone. For now. Perhaps light or the right note would wake it.")
        }
        e.talked = true
        return Outcome("You speak to the ${e.kind.title.lowercase()}.", Sfx.HUM, opensDialogue = true)
    }

    private fun collect(e: Entity): Outcome {
        if (e.kind != Kind.ARTIFACT) return Outcome("That can't be carried.")
        val name = artifactNames[(e.id * 7 + satchel.size) % artifactNames.size]
        e.collected = true
        satchel += name
        return Outcome("Collected: $name. It's in your satchel.", Sfx.CHIME)
    }

    private fun read(e: Entity): Outcome {
        if (e.kind != Kind.SYMBOL) return Outcome("There's nothing written there.")
        if (!(lantern && e.lit > 0.3f) && !e.activated) {
            return Outcome("Too dark to read. Hold the lantern light over it.")
        }
        return Outcome("The marks shift as you read them, settling into a line of test text: \"What is shown in the light was always there.\"", Sfx.PAGE)
    }

    private fun activate(e: Entity): Outcome = when (e.kind) {
        Kind.DOORWAY -> if (e.activated) Outcome("The arch is already open.")
            else Outcome("You press the cold stone. Nothing moves. Perhaps it answers to a sound: the resonance fork.", Sfx.THUD)
        Kind.SYMBOL -> igniteSymbol(e)
        else -> Outcome("Nothing happens.")
    }

    private fun igniteSymbol(e: Entity): Outcome {
        if (e.activated) return Outcome("The symbol is already burning.")
        e.activated = true
        trigger(Effect.FOG)
        spawnRequests += SpawnRequest(Kind.WISP, e.home + Vec3(0f, 0f, 0f), e.yaw)
        return Outcome("The symbol catches like a struck match. Fog rolls out from the lines, and a light rises from the centre.", Sfx.HUM)
    }

    private fun useTool(e: Entity): Outcome = when (tool) {
        Tool.NONE -> Outcome("You have nothing in hand.")
        Tool.MAGNIFIER -> examine(e, deep = true)
        Tool.FORK -> when (e.kind) {
            Kind.DOORWAY -> if (e.activated) Outcome("The arch is already open.", Sfx.BELL) else {
                e.activated = true
                Outcome("The fork's note fills the arch. The stone answers, and the space inside begins to turn.", Sfx.BELL)
            }
            Kind.GARGOYLE -> { e.agitation = 1f; Outcome("The stone shudders. Its head turns, very slightly, toward you.", Sfx.BELL) }
            Kind.SYMBOL -> igniteSymbol(e).copy(sfx = Sfx.BELL)
            else -> Outcome("The note rings out. Nothing answers.", Sfx.BELL)
        }
        Tool.WATCH -> { e.frozenFor = 8f; Outcome("You open the watch. The ${e.kind.title.lowercase()} stops mid-movement, held in a stilled second.", Sfx.TICK) }
        Tool.DISRUPTOR -> when (e.kind) {
            Kind.GHOST, Kind.EYES, Kind.MOTH, Kind.WISP -> {
                e.dispersedFor = 6f
                Outcome("A crackle of blue light. The ${e.kind.title.lowercase()} scatters like smoke, and will gather again.", Sfx.WHOOSH)
            }
            Kind.GARGOYLE -> Outcome("The stone drinks the charge and does not care.", Sfx.THUD)
            else -> Outcome("The charge dissipates. This isn't a spirit.", Sfx.THUD)
        }
    }

}
