package com.unquietmile.app.ui.sandbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.sandbox.Sandbox
import com.unquietmile.app.ui.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.sin

/** One Spectacles lens. Only three reveal hidden things; the rest are looks to compare. */
data class LensDef(val id: String, val name: String, val reveals: Boolean, val note: String, val matrix: FloatArray)

object Optics {
    private fun m(vararg v: Float) = v

    val lenses = listOf(
        LensDef("observer", "Observer", true, "Clear, cold sight. Reveals marks meant for the Observer.",
            m(0.75f, 0.15f, 0.1f, 0f, -6f, 0.1f, 0.8f, 0.15f, 0f, 0f, 0.1f, 0.2f, 0.9f, 0f, 18f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("victorian", "Victorian", true, "Sepia, as it looked in 1897. Reveals period details.",
            m(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("cipher", "Cipher", true, "Green phosphor, high contrast. Reveals hidden writing.",
            m(0.2f, 0.4f, 0.1f, 0f, -30f, 0.4f, 1.1f, 0.3f, 0f, -20f, 0.1f, 0.3f, 0.1f, 0f, -30f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("temporal", "Temporal", false, "Look only: faded, washed-out time.",
            m(0.6f, 0.3f, 0.1f, 0f, 30f, 0.25f, 0.6f, 0.15f, 0f, 30f, 0.2f, 0.3f, 0.5f, 0f, 30f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("spectral", "Spectral", false, "Look only: pale blue ghost light.",
            m(0.3f, 0.3f, 0.3f, 0f, 0f, 0.35f, 0.45f, 0.35f, 0f, 10f, 0.5f, 0.6f, 0.7f, 0f, 40f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("abyssal", "Abyssal", false, "Look only: deep, drowned dark.",
            m(0.2f, 0.2f, 0.1f, 0f, -20f, 0.15f, 0.4f, 0.2f, 0f, -10f, 0.2f, 0.4f, 0.5f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("mechanist", "Mechanist", false, "Look only: brass and soot.",
            m(0.9f, 0.4f, 0.1f, 0f, -10f, 0.5f, 0.6f, 0.1f, 0f, -20f, 0.2f, 0.2f, 0.2f, 0f, -20f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("oneiric", "Oneiric", false, "Look only: dream violet.",
            m(0.8f, 0.2f, 0.3f, 0f, 20f, 0.2f, 0.6f, 0.3f, 0f, 0f, 0.4f, 0.2f, 0.9f, 0f, 30f, 0f, 0f, 0f, 1f, 0f)),
        LensDef("pursuer", "Pursuer", false, "Look only: blood red, for the chase.",
            m(1.1f, 0.3f, 0.1f, 0f, 10f, 0.1f, 0.3f, 0.1f, 0f, -20f, 0.1f, 0.2f, 0.2f, 0f, -20f, 0f, 0f, 0f, 1f, 0f)),
    )
    val byId = lenses.associateBy { it.id }
    fun matrix(id: String) = ColorMatrix(byId[id]?.matrix ?: lenses[0].matrix)

    /** Transition styles to compare. Presentation only: they never change what the rules see. */
    val transitions = listOf("iris" to "Iris", "crossfade" to "Crossfade", "inkbleed" to "Ink bleed", "flicker" to "Flicker", "instant" to "Instant")
}

/** Presentation-only optics settings shared by the sandbox screens (not saved, not part of the rules). */
class OpticsUi {
    var transition by mutableStateOf("iris")
    var durationMs by mutableIntStateOf(900)
    var goggles by mutableStateOf(true)
    var darkness by mutableStateOf(0.35f)
}

val LocalOptics = staticCompositionLocalOf<OpticsUi?> { null }

/** The Veil's 0..1 progress for the current Spectacles state, animated with the chosen duration. */
@Composable
fun veilProgress(sandbox: Sandbox, optics: OpticsUi): Float {
    val veil by sandbox.veil.collectAsStateWithLifecycle()
    val p by animateFloatAsState(if (veil) 1f else 0f, tween(if (optics.transition == "instant") 0 else optics.durationMs), label = "veil")
    return p
}

/** Draws [ordinary], then [veil] revealed by the chosen transition at [progress]. */
@Composable
fun VeilStack(progress: Float, transition: String, modifier: Modifier = Modifier, ordinary: @Composable () -> Unit, veil: @Composable () -> Unit) {
    val time by produceState(0L) { while (true) { value = System.currentTimeMillis(); delay(60) } }
    Box(modifier) {
        ordinary()
        if (progress > 0f) {
            val alpha = when (transition) {
                "crossfade" -> progress
                "flicker" -> if (progress >= 1f) 1f else if (((time / 60) * 7919 % 100) / 100f < progress) 1f else 0f
                "instant" -> if (progress > 0.5f) 1f else 0f
                else -> 1f
            }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { this.alpha = alpha }
                    .drawWithContent {
                        when (transition) {
                            "iris" -> {
                                val r = hypot(size.width, size.height) / 2 * progress
                                val path = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r)) }
                                clipPath(path) { this@drawWithContent.drawContent() }
                            }
                            "inkbleed" -> {
                                // Blots spreading from fixed points, like ink in water.
                                val path = Path()
                                val pts = listOf(0.2f to 0.3f, 0.7f to 0.2f, 0.5f to 0.6f, 0.15f to 0.85f, 0.85f to 0.75f, 0.45f to 0.1f)
                                val maxR = hypot(size.width, size.height) * 0.6f
                                pts.forEachIndexed { i, (x, y) ->
                                    val wobble = 1f + 0.08f * sin(time / 300.0 + i).toFloat()
                                    val r = maxR * progress * (0.6f + 0.1f * i) * wobble
                                    path.addOval(androidx.compose.ui.geometry.Rect(Offset(size.width * x, size.height * y), r))
                                }
                                clipPath(path) { this@drawWithContent.drawContent() }
                            }
                            else -> drawContent()
                        }
                    },
            ) { veil() }
        }
    }
}

/** The Victorian goggles: two brass-rimmed lenses with the world dimmed outside them. */
@Composable
fun GogglesFrame(progress: Float, darkness: Float, modifier: Modifier = Modifier) {
    if (progress <= 0f) return
    Canvas(modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val r = size.minDimension * 0.47f
        val c1 = Offset(size.width * 0.5f, size.height * 0.5f - r * 0.55f)
        val c2 = Offset(size.width * 0.5f, size.height * 0.5f + r * 0.55f)
        val wide = size.width > size.height
        val a = if (wide) Offset(size.width * 0.5f - r * 0.55f, size.height / 2) else c1
        val b = if (wide) Offset(size.width * 0.5f + r * 0.55f, size.height / 2) else c2
        drawRect(Color.Black.copy(alpha = 0.92f * progress))
        drawCircle(Color.Black, r * 0.62f, a, blendMode = BlendMode.Clear)
        drawCircle(Color.Black, r * 0.62f, b, blendMode = BlendMode.Clear)
        // Vignette inside the lenses, then the brass rims and a few rivets.
        for (c in listOf(a, b)) {
            drawCircle(
                Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = darkness * progress)), c, r * 0.62f),
                r * 0.62f, c,
            )
            drawCircle(Palette.Brass.copy(alpha = progress), r * 0.62f, c, style = Stroke(width = 10f))
            drawCircle(Palette.BrassDim.copy(alpha = progress), r * 0.66f, c, style = Stroke(width = 4f))
            for (k in 0 until 8) {
                val ang = Math.toRadians(k * 45.0 + 22.5)
                drawCircle(Palette.Brass.copy(alpha = progress), 5f, Offset(c.x + (r * 0.64f * kotlin.math.cos(ang)).toFloat(), c.y + (r * 0.64f * sin(ang)).toFloat()))
            }
        }
    }
}

/** Lower or lift the Spectacles and pick a lens. Lowering needs a safe stop. */
@Composable
fun SpectaclesBar(sandbox: Sandbox, onMessage: (String) -> Unit) {
    val veil by sandbox.veil.collectAsStateWithLifecycle()
    val lens by sandbox.lens.collectAsStateWithLifecycle()
    val safe by sandbox.safe.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!safe) OutlinedButton(onClick = { sandbox.confirmSafe(true) }) { Text("I've stopped somewhere safe") }
            Button(onClick = { scope.launch { sandbox.setVeil(!veil)?.let(onMessage) } }) {
                Text(if (veil) "Lift the Spectacles" else "Lower the Spectacles")
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Optics.lenses.forEach { l ->
                FilterChip(selected = l.id == lens, onClick = { scope.launch { sandbox.setLens(l.id) } }, label = { Text(l.name + if (l.reveals) "" else " (look)") })
            }
        }
        Text(Optics.byId[lens]?.note ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
