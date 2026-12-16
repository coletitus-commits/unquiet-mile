package com.unquietmile.app.field

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Field (live AR) game model. Plain Kotlin with no Android, ARCore or OpenGL types, so the
 * rules can be unit tested and carried to another platform later. The AR layer (field/ar)
 * only feeds in camera poses and "how lit is each thing", and reads back what to draw.
 */

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun length() = sqrt(x * x + y * y + z * z)
    fun flat() = Vec3(x, 0f, z)
    fun normalized(): Vec3 { val l = length(); return if (l < 1e-5f) Vec3(0f, 0f, 0f) else this * (1f / l) }
    companion object { val ZERO = Vec3(0f, 0f, 0f) }
}

/** What a placed thing is. Sizes are in metres. */
enum class Kind(
    val title: String,
    val blurb: String,
    val width: Float,
    val height: Float,
    /** Floats this high above the floor (for things that hover). */
    val hover: Float,
    /** Only shows where the lantern's light falls, until it has been found. */
    val concealed: Boolean,
    /** Still faintly seen in lantern darkness (its own light). */
    val glows: Boolean,
    val creature: Boolean,
) {
    GHOST("Spectre", "A pale, drifting figure.", 0.9f, 1.8f, 0.15f, false, false, true),
    DOORWAY("Veil doorway", "An arch of old stone, standing where no wall is.", 1.3f, 2.3f, 0f, false, false, false),
    ARTIFACT("Floating artifact", "A small object turning slowly in the air.", 0.28f, 0.28f, 1.15f, true, false, false),
    GARGOYLE("Gargoyle", "A crouched stone watcher.", 0.9f, 1.1f, 0f, false, false, true),
    SYMBOL("Occult symbol", "Marks burned into the ground.", 1.4f, 1.4f, 0.01f, true, true, false),
    EYES("Watching eyes", "Two points of light that do not like to be seen.", 0.5f, 0.25f, 1.5f, false, true, true),
    MOTH("Lantern moth", "A pale moth the size of a hand, drawn to light.", 0.35f, 0.35f, 1.3f, false, true, true),
    WISP("Will-o'-wisp", "A drifting point of cold light.", 0.35f, 0.35f, 1.2f, false, true, true),
}

/** Hand-held instruments. The lantern is separate: it is a mode, not a tool you point. */
enum class Tool(val title: String, val note: String) {
    NONE("Bare hands", "Examine, speak, collect."),
    MAGNIFIER("Occult magnifier", "Examining shows more."),
    FORK("Resonance fork", "Rings mechanisms awake."),
    WATCH("Protective watch", "Stills a thing in time for a few seconds."),
    DISRUPTOR("Aetheric disruptor", "Scatters spirits for a little while."),
}

enum class Action(val label: String) {
    EXAMINE("Examine"), SPEAK("Speak"), COLLECT("Collect"), REVEAL("Read it"),
    ACTIVATE("Activate"), USE_TOOL("Use tool"),
}

/** Short-lived effects a developer can trigger, or things can cause. */
enum class Effect(val title: String, val seconds: Float) {
    FOG("Fog surge", 8f), TREMOR("Veil tremor", 2.5f), FROST("Cold breath", 7f),
    WHISPERS("Whispers", 9f), DEEPEN("Darkness deepens", 8f), FLICKER("Lantern gutters", 4f),
}

enum class Sfx { NONE, BELL, CHIME, WHOOSH, TICK, THUD, PAGE, HUM }

class Entity(val id: Int, val kind: Kind, var home: Vec3, var yaw: Float) {
    /** Movement away from its anchor (retreat, flight, attraction), in world metres. */
    var offset = Vec3.ZERO
    var age = 0f
    /** 0..1, how much light is on it this frame (from the AR layer). */
    var lit = 0f
    var litTime = 0f
    var revealed = !kind.concealed
    /** 0 = gone, 1 = fully formed. Fades in on spawn and back after being scattered. */
    var form = 0f
    var dispersedFor = 0f
    var frozenFor = 0f
    var agitation = 0f
    var activated = false
    /** Doorway opening, 0..1. */
    var open = 0f
    var collected = false
    var talked = false
    var fledFor = 0f
    var removed = false

    fun position(): Vec3 = home + offset
    val frozen get() = frozenFor > 0f
}

data class Outcome(val text: String, val sfx: Sfx = Sfx.NONE, val opensDialogue: Boolean = false)

data class SpawnRequest(val kind: Kind, val at: Vec3, val yaw: Float)

/** The developer's choice of what to put where, relative to where the phone is now. */
data class Placement(val pos: Vec3, val yaw: Float)

object Placer {
    /**
     * Where to put [kind] at [distance] metres, [angleDeg] to the right of where the camera
     * faces (projected flat), standing on a floor at [floorY]. The yaw turns the thing to face
     * the camera. Pure maths, so the dev test set lands the same way every time.
     */
    fun place(kind: Kind, camera: Vec3, forward: Vec3, floorY: Float, distance: Float, angleDeg: Float): Placement {
        var f = forward.flat().normalized()
        if (f.length() < 0.5f) f = Vec3(0f, 0f, -1f)
        val a = Math.toRadians(angleDeg.toDouble()).toFloat()
        // Rotate clockwise seen from above: right of forward is positive.
        val dir = Vec3(f.x * cos(a) - f.z * sin(a), 0f, f.x * sin(a) + f.z * cos(a))
        val p = Vec3(camera.x + dir.x * distance, floorY, camera.z + dir.z * distance)
        val toCam = (camera - p).flat()
        val yaw = atan2(toCam.x, toCam.z)
        return Placement(p, yaw)
    }

    /** The five-object test set: a spread around the player, all within a few steps. */
    val testSet = listOf(
        Triple(Kind.GHOST, 3.0f, 0f),
        Triple(Kind.DOORWAY, 4.0f, -38f),
        Triple(Kind.ARTIFACT, 1.8f, 12f),
        Triple(Kind.GARGOYLE, 3.2f, 40f),
        Triple(Kind.SYMBOL, 2.2f, -14f),
    )

    /** Default distance for one dev spawn straight ahead. */
    fun defaultDistance(kind: Kind) = when (kind) {
        Kind.ARTIFACT, Kind.MOTH, Kind.WISP -> 1.6f
        Kind.SYMBOL -> 2.0f
        Kind.EYES -> 3.5f
        Kind.DOORWAY -> 3.5f
        else -> 2.8f
    }
}
