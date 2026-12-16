package com.unquietmile.app.lens

import android.content.Context
import android.graphics.ColorMatrix
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Every adjustable part of the Cartographer's Lens. Neutral values leave the camera untouched. */
@Serializable
data class LensSettings(
    /** 0 = black and white, 1 = normal colour. */
    val saturation: Float = 1f,
    /** 0..1 blend toward an old-photograph brown. */
    val sepia: Float = 0f,
    /** -1 cold blue .. +1 warm amber. */
    val warmth: Float = 0f,
    /** 1 = normal. */
    val contrast: Float = 1f,
    /** 0 = normal, 1 = very dark. */
    val darkness: Float = 0f,
    val grain: Float = 0f,
    val vignette: Float = 0f,
    val fog: Float = 0f,
    /** Gaslight flicker of the overall light. */
    val flicker: Float = 0f,
    /** 0..1 blend toward a live ink-engraving drawing (Android 13+). */
    val engraving: Float = 0f,
) {
    val isPlain get() = this == LensSettings()
}

@Serializable
data class LensPreset(val name: String, val settings: LensSettings, val builtIn: Boolean = false)

object LensLooks {
    val plain = LensPreset("Unmodified", LensSettings(), true)
    val builtIn = listOf(
        LensPreset("Gothic Noir", LensSettings(saturation = 0f, contrast = 1.55f, darkness = 0.3f, grain = 0.5f, vignette = 0.85f, fog = 0.15f), true),
        LensPreset("Victorian Sepia", LensSettings(saturation = 0f, sepia = 1f, contrast = 1.2f, darkness = 0.05f, grain = 0.45f, vignette = 0.6f), true),
        LensPreset("Cold Desaturated", LensSettings(saturation = 0.25f, warmth = -0.7f, contrast = 1.15f, darkness = 0.15f, grain = 0.2f, vignette = 0.45f), true),
        LensPreset("Warm Gaslight", LensSettings(saturation = 0.75f, warmth = 0.85f, contrast = 1.1f, darkness = 0.25f, grain = 0.25f, vignette = 0.75f, flicker = 0.5f), true),
        LensPreset("Victorian Engraving", LensSettings(contrast = 1.1f, engraving = 1f, grain = 0.12f, vignette = 0.55f), true),
        LensPreset("Fog Bound", LensSettings(saturation = 0.4f, warmth = -0.2f, contrast = 0.9f, darkness = 0.1f, grain = 0.2f, vignette = 0.5f, fog = 0.85f), true),
        plain,
    )

    fun matrix(s: LensSettings): ColorMatrix {
        val m = ColorMatrix()
        m.setSaturation(s.saturation.coerceIn(0f, 2f))
        if (s.sepia > 0f) {
            val a = s.sepia.coerceIn(0f, 1f); val b = 1f - a
            m.postConcat(ColorMatrix(floatArrayOf(
                b + a * 0.393f, a * 0.769f, a * 0.189f, 0f, 0f,
                a * 0.349f, b + a * 0.686f, a * 0.168f, 0f, 0f,
                a * 0.272f, a * 0.534f, b + a * 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        if (s.warmth != 0f) {
            val w = s.warmth.coerceIn(-1f, 1f)
            m.postConcat(ColorMatrix(floatArrayOf(
                1f + 0.18f * w, 0f, 0f, 0f, 8f * w,
                0f, 1f + 0.04f * w, 0f, 0f, 0f,
                0f, 0f, 1f - 0.22f * w, 0f, -8f * w,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        val c = s.contrast.coerceIn(0.5f, 2.5f)
        val t = 128f * (1f - c) - 110f * s.darkness.coerceIn(0f, 1f)
        val k = c * (1f - 0.35f * s.darkness.coerceIn(0f, 1f))
        m.postConcat(ColorMatrix(floatArrayOf(
            k, 0f, 0f, 0f, t,
            0f, k, 0f, 0f, t,
            0f, 0f, k, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        )))
        return m
    }
}

/** Saved presets and the last-used settings, kept in SharedPreferences "lens" (included in backups). */
class LensStore(context: Context) {
    private val sp = context.getSharedPreferences("lens", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val listSer = ListSerializer(LensPreset.serializer())

    private val _presets = MutableStateFlow(load())
    val presets: StateFlow<List<LensPreset>> = _presets

    private val _current = MutableStateFlow(
        sp.getString("current", null)?.let { runCatching { json.decodeFromString(LensSettings.serializer(), it) }.getOrNull() }
            ?: LensLooks.builtIn.first().settings
    )
    val current: StateFlow<LensSettings> = _current

    private val _currentName = MutableStateFlow(sp.getString("currentName", LensLooks.builtIn.first().name) ?: "")
    val currentName: StateFlow<String> = _currentName

    private fun load(): List<LensPreset> =
        sp.getString("presets", null)?.let { runCatching { json.decodeFromString(listSer, it) }.getOrNull() } ?: emptyList()

    fun all(): List<LensPreset> = LensLooks.builtIn + _presets.value

    fun setCurrent(settings: LensSettings, name: String = "Custom") {
        _current.value = settings
        _currentName.value = name
        sp.edit().putString("current", json.encodeToString(LensSettings.serializer(), settings)).putString("currentName", name).apply()
    }

    fun savePreset(name: String, settings: LensSettings) {
        val clean = name.trim().ifEmpty { "My preset" }
        val list = _presets.value.filterNot { it.name == clean } + LensPreset(clean, settings)
        _presets.value = list
        sp.edit().putString("presets", json.encodeToString(listSer, list)).apply()
        setCurrent(settings, clean)
    }

    fun deletePreset(name: String) {
        val list = _presets.value.filterNot { it.name == name }
        _presets.value = list
        sp.edit().putString("presets", json.encodeToString(listSer, list)).apply()
    }
}
