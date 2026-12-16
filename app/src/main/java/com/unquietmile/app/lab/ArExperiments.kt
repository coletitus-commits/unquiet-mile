package com.unquietmile.app.lab

/**
 * The AR Laboratory's experiments. "Compass" ones pin a drawn placeholder to a compass
 * direction and tilt (no ARCore needed). The rest need ARCore and arrive in a later release.
 */
data class ArExperiment(
    val id: String,
    val name: String,
    val description: String,
    val available: Boolean,
    /** Default tilt for the placeholder: + above the horizon (rooftops), - below (ground). */
    val elevationDeg: Float = 0f,
    val comingIn: String? = null,
)

object ArExperiments {
    const val ENVELOPE = "envelope"
    const val EVIDENCE = "evidence"
    const val LANTERN = "lantern"
    const val GHOST = "ghost"
    const val GARGOYLE = "gargoyle"
    const val DOORWAY = "doorway"
    const val TRANSITION = "transition"
    const val ENVIRONMENT = "environment"
    const val SCULPTURE = "sculpture"
    const val PRESENCE = "presence"

    val all = listOf(
        ArExperiment(SCULPTURE, "Living sculpture", "The sculpture wakes: each figure sways, turns its head, talks and bickers with the others. Mark each face on a photo as \"Head\" first.", true),
        ArExperiment(PRESENCE, "Presence and lantern", "The screen sinks into darkness and whispers drift around you. Raise the lantern and sweep it to find the hidden clue.", true),
        ArExperiment(ENVELOPE, "Sealed envelope", "A wax-sealed envelope hangs at the spot. Tap to open a placeholder letter.", true, -5f),
        ArExperiment(EVIDENCE, "Tap-to-collect evidence", "Three placeholder clues scattered around the spot. Find and tap each one.", true, -10f),
        ArExperiment(LANTERN, "Antique lantern", "A flickering lantern with a glow that lights the scene around it.", true, -8f),
        ArExperiment(GHOST, "Ghostly figure", "A translucent figure fades in, drifts and fades away.", true, 0f),
        ArExperiment(GARGOYLE, "Rooftop gargoyle", "A stone gargoyle perched above the roofline. Aim it with a Rooftop marker for best results.", true, 18f),
        ArExperiment(DOORWAY, "Mysterious doorway", "A glowing doorway outline. Tap to make it open with light.", true, -3f),
        ArExperiment(TRANSITION, "Victorian transition", "Fades the place's Victorian artwork over the live camera. Needs artwork on the place.", true, 0f),
        ArExperiment(ENVIRONMENT, "Crows and drifting fog", "Animated crows wheel overhead while fog rolls along the ground.", true, 10f),
        ArExperiment("surface", "Surface-anchored envelope", "Sits on a real table, wall or pavement and stays put as you walk around it.", false, comingIn = "0.4.0 (ARCore)"),
        ArExperiment("occlusion", "Depth occlusion", "Real objects pass in front of AR objects.", false, comingIn = "0.4.0 (ARCore)"),
        ArExperiment("sky", "Sky replacement", "Swaps the real sky for a Victorian one.", false, comingIn = "0.4.0"),
        ArExperiment("cobbles", "Cobblestone overlay", "Lays cobblestones over the real pavement.", false, comingIn = "0.4.0 (ARCore)"),
        ArExperiment("sign", "Victorian sign replacement", "Covers a real sign with a period one.", false, comingIn = "0.4.0 (ARCore)"),
        ArExperiment("geospatial", "Geospatial anchoring", "Pins objects to exact map coordinates using Google's street imagery.", false, comingIn = "0.5.0 (free Google Cloud key)"),
    )

    val byId = all.associateBy { it.id }
}
