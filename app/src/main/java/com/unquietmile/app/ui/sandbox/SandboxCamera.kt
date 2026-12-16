package com.unquietmile.app.ui.sandbox

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.View
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.unquietmile.app.lab.Anchors
import com.unquietmile.app.lens.LensOverlays
import com.unquietmile.app.lens.LensSettings
import com.unquietmile.app.lens.rememberCameraPreview
import com.unquietmile.app.sandbox.Move
import com.unquietmile.app.sandbox.Sandbox
import com.unquietmile.app.sensors.OrientationReading
import com.unquietmile.app.sensors.OrientationTracker
import com.unquietmile.app.ui.Palette
import com.unquietmile.app.ui.rememberCurrentLocation
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// ---------------------------------------------------------------- shared camera pieces

/** Live heading and smoothed tilt from the rotation-vector sensor. */
@Composable
fun rememberOrientation(): Pair<OrientationReading?, Float> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val tracker = remember { OrientationTracker(context) }
    val here by rememberCurrentLocation()
    var o by remember { mutableStateOf<OrientationReading?>(null) }
    var elev by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(here) { here?.let { tracker.updateDeclination(it) } }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            tracker.readings().collect { r -> o = r; elev += 0.25f * (r.cameraElevationDeg - elev) }
        }
    }
    return o to elev
}

/** The live camera with the current Spectacles lens applied while the Veil is down. */
@Composable
fun SpectaclesCamera(preview: PreviewView, veil: Boolean, lens: String) {
    LaunchedEffect(veil, lens) {
        if (veil) {
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(Optics.byId[lens]?.matrix ?: Optics.lenses[0].matrix) }
            preview.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        } else preview.setLayerType(View.LAYER_TYPE_NONE, null)
    }
    AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
}

/**
 * Plays the chosen transition over the live camera: a frozen frame of the previous look recedes
 * (iris, ink bleed, crossfade, flicker or instantly) to show the new look underneath.
 */
@Composable
fun TransitionOverlay(preview: PreviewView, veil: Boolean, lens: String, optics: OpticsUi) {
    var snapshot by remember { mutableStateOf<Bitmap?>(null) }
    var snapshotFilter by remember { mutableStateOf<ColorFilter?>(null) }
    val anim = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(veil) {
        if (first) { first = false; return@LaunchedEffect }
        // The look we are leaving: unfiltered when lowering, the lens when lifting.
        snapshot = runCatching { preview.bitmap }.getOrNull()
        snapshotFilter = if (veil) null else ColorFilter.colorMatrix(Optics.matrix(lens))
        anim.snapTo(0f)
        anim.animateTo(1f, tween(if (optics.transition == "instant") 0 else optics.durationMs))
        snapshot = null
    }
    val bmp = snapshot ?: return
    val p = anim.value
    val time by produceState(0L) { while (true) { value = withFrameMillis { it } } }
    Box(
        Modifier.fillMaxSize().drawWithContent {
            when (optics.transition) {
                "iris" -> {
                    val r = hypot(size.width, size.height) / 2 * p
                    val path = Path().apply { addOval(Rect(center, r)) }
                    clipPath(path, ClipOp.Difference) { this@drawWithContent.drawContent() }
                }
                "inkbleed" -> {
                    val path = Path()
                    val pts = listOf(0.2f to 0.3f, 0.7f to 0.2f, 0.5f to 0.6f, 0.15f to 0.85f, 0.85f to 0.75f, 0.45f to 0.1f)
                    val maxR = hypot(size.width, size.height) * 0.6f
                    pts.forEachIndexed { i, (x, y) ->
                        val wob = 1f + 0.08f * sin(time / 300.0 + i).toFloat()
                        path.addOval(Rect(Offset(size.width * x, size.height * y), maxR * p * (0.6f + 0.1f * i) * wob))
                    }
                    clipPath(path, ClipOp.Difference) { this@drawWithContent.drawContent() }
                }
                "crossfade" -> drawContext.canvas.let { drawContent() }
                "flicker" -> if (((time / 60) * 7919 % 100) / 100f >= p) drawContent()
                else -> if (p < 0.5f) drawContent()
            }
        },
    ) {
        Image(
            bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, colorFilter = snapshotFilter,
            alpha = if (optics.transition == "crossfade") 1f - p else 1f, modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Fog, grain and a pale flicker while the Veil is down. */
@Composable
fun VeilAtmosphere(veil: Boolean) {
    if (!veil) return
    LensOverlays(LensSettings(grain = 0.25f, vignette = 0.5f, fog = 0.35f, flicker = 0.15f))
}

@Composable
private fun CameraTopBar(title: String, onBack: () -> Unit, label: String, labelColor: Color) {
    Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Palette.Parchment) }
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Parchment)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = labelColor)
    }
}

// ---------------------------------------------------------------- Spectacles over the live camera

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SandboxSpectaclesScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val optics = SandboxOptics.ui
    val veil by sb.veil.collectAsStateWithLifecycle()
    val lens by sb.lens.collectAsStateWithLifecycle()
    val preview = rememberCameraPreview()
    val progress = veilProgress(sb, optics)
    val (o, elev) = rememberOrientation()
    val context = LocalContext.current
    val position by rememberCurrentLocation()
    LaunchedEffect(position) { position?.let { sb.onPosition(it) } }
    // A hidden symbol, pinned to a compass direction, that only the Cipher lens shows in the Veil.
    var symbolHeading by remember { mutableStateOf<Float?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        SpectaclesCamera(preview, veil, lens)
        TransitionOverlay(preview, veil, lens, optics)
        VeilAtmosphere(veil && progress >= 1f)
        val sym = symbolHeading
        if (sym != null && veil && lens == "cipher" && o != null) {
            Canvas(Modifier.fillMaxSize()) {
                val pxPerDeg = size.height / Anchors.SCREEN_V_FOV
                val dx = Anchors.angleDiff(sym, o.cameraHeadingDeg) * pxPerDeg
                val dy = (elev - 0f) * pxPerDeg
                drawSigil(Offset(size.width / 2 + dx, size.height / 2 + dy), size.minDimension * 0.12f, progress)
            }
        }
        if (optics.goggles) GogglesFrame(progress, optics.darkness)
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            CameraTopBar("Penumbral Spectacles", nav.back, "Real: live camera with a colour lens. Hidden symbols are pinned by compass (simulated AR).", Palette.Verdigris)
            Column(Modifier.weight(1f)) {}
            Column(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SpectaclesBar(sb) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Optics.transitions.forEach { (id, name) -> FilterChip(selected = optics.transition == id, onClick = { optics.transition = id }, label = { Text(name) }) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { symbolHeading = o?.cameraHeadingDeg }) { Text(if (symbolHeading == null) "Hide a symbol where I'm facing" else "Move the hidden symbol here") }
                    if (symbolHeading != null) Text("Find it with the Cipher lens", style = MaterialTheme.typography.labelSmall, color = Palette.ParchmentDim)
                }
            }
        }
    }
}

private fun DrawScope.drawSigil(c: Offset, r: Float, alpha: Float) {
    val col = Color(0xFF9CFFB0).copy(alpha = 0.85f * alpha)
    drawCircle(col, r, c, style = Stroke(4f))
    drawCircle(col, r * 0.62f, c, style = Stroke(3f))
    val tri = Path().apply {
        for (k in 0..3) {
            val a = -PI / 2 + k * 2 * PI / 3
            val p = Offset(c.x + (r * 0.62f * cos(a)).toFloat(), c.y + (r * 0.62f * sin(a)).toFloat())
            if (k == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
    }
    drawPath(tri, col, style = Stroke(3f))
    drawLine(col, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 2f)
}

// ---------------------------------------------------------------- creatures and confrontations

/** Presentation settings for creatures (looks only; balance lives in the rules). */
object CreatureLook {
    var style by mutableStateOf("pinned")   // pinned to compass, or fixed to the screen
    var scale by mutableFloatStateOf(1f)
    var bob by mutableFloatStateOf(1f)
    var opacity by mutableFloatStateOf(0.9f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SandboxCreaturesScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    val veil by sb.veil.collectAsStateWithLifecycle()
    val lens by sb.lens.collectAsStateWithLifecycle()
    val safe by sb.safe.collectAsStateWithLifecycle()
    val optics = SandboxOptics.ui
    val preview = rememberCameraPreview()
    val progress = veilProgress(sb, optics)
    val (o, elev) = rememberOrientation()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val position by rememberCurrentLocation()
    LaunchedEffect(position) { position?.let { sb.onPosition(it) } }
    LaunchedEffect(Unit) { sb.ensureReady() }
    fun toast(m: String?) { m?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }

    val fight = remember(version) { sb.state.fight?.copy() }
    var anchorHeading by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(fight?.creatureId) { if (fight != null && anchorHeading == null) anchorHeading = o?.cameraHeadingDeg }
    // A flash and shake whenever the creature's integrity drops.
    var lastIntegrity by remember { mutableStateOf<Int?>(null) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(fight?.integrity) {
        val now = fight?.integrity
        if (now != null && lastIntegrity != null && now < lastIntegrity!!) { shake.snapTo(1f); shake.animateTo(0f, tween(450)) }
        lastIntegrity = now
    }
    val t by produceState(0L) { val s = withFrameMillis { it }; while (true) { value = withFrameMillis { it } - s } }
    var showLook by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        SpectaclesCamera(preview, veil, lens)
        TransitionOverlay(preview, veil, lens, optics)
        VeilAtmosphere(veil && progress >= 1f)
        if (fight != null) {
            val c = sb.data.creature(fight.creatureId)
            Canvas(Modifier.fillMaxSize()) {
                val pxPerDeg = size.height / Anchors.SCREEN_V_FOV
                val pinned = CreatureLook.style == "pinned" && o != null && anchorHeading != null
                val dx = if (pinned) Anchors.angleDiff(anchorHeading!!, o!!.cameraHeadingDeg) * pxPerDeg else 0f
                val dy = if (pinned) elev * pxPerDeg * 0.6f else 0f
                val bob = sin(t / 600.0).toFloat() * 18f * CreatureLook.bob
                val jitter = shake.value * 24f * sin(t / 20.0).toFloat()
                val center = Offset(size.width / 2 + dx + jitter, size.height * 0.45f + dy + bob)
                val r = size.minDimension * 0.22f * CreatureLook.scale
                val alpha = CreatureLook.opacity * (fight.integrity.toFloat() / fight.maxIntegrity * 0.6f + 0.4f)
                when (fight.creatureId) {
                    "cr.001" -> drawWisp(center, r, t, alpha, shake.value)
                    "cr.002" -> drawHound(center, r, t, alpha, shake.value)
                    else -> drawWraith(center, r, t, alpha, shake.value)
                }
                if (pinned && kotlin.math.abs(dx) > size.width / 2) {
                    // Off screen: a brass arrow at the edge pointing to it.
                    val left = dx < 0
                    val x = if (left) 40f else size.width - 40f
                    val p = Path().apply {
                        moveTo(x + if (left) -20f else 20f, size.height / 2)
                        lineTo(x + if (left) 20f else -20f, size.height / 2 - 28f)
                        lineTo(x + if (left) 20f else -20f, size.height / 2 + 28f); close()
                    }
                    drawPath(p, Palette.Brass)
                }
            }
            if (c != null) Unit
        }
        if (optics.goggles) GogglesFrame(progress, optics.darkness)

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            CameraTopBar(
                "Creatures and confrontations", nav.back,
                "Simulated AR: drawn over the live camera and pinned to a compass direction. It won't sit on the ground or hide behind things yet; true ARCore placement is next.",
                Palette.Amber,
            )
            Column(Modifier.weight(1f)) {}
            Column(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.65f)).padding(10.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!safe) OutlinedButton(onClick = { sb.confirmSafe(true) }) { Text("I've stopped somewhere safe") }
                    OutlinedButton(onClick = { scope.launch { toast(sb.setVeil(!veil)) } }) { Text(if (veil) "Lift Spectacles" else "Lower Spectacles") }
                    TextButton(onClick = { showLook = !showLook }) { Text("Look") }
                }
                if (showLook) CreatureLookPanel(onPin = { anchorHeading = o?.cameraHeadingDeg })
                if (fight == null) {
                    Text("Choose a creature to face. Retreating or running out of resolve costs nothing.", color = Palette.Parchment, style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        sb.data.creatures.forEach { c ->
                            AssistChip(onClick = {
                                scope.launch {
                                    val err = sb.act { startFight(c.id, forced = false) }
                                    if (err == null) anchorHeading = o?.cameraHeadingDeg
                                    toast(err)
                                }
                            }, label = { Text(c.name + if (c.id in sb.state.bestiary) " ✓" else "") })
                        }
                    }
                    sb.state.log.take(3).forEach { Text(it, color = Palette.ParchmentDim, style = MaterialTheme.typography.bodySmall) }
                } else {
                    FightPanel(sb, fight.creatureId, onMove = { mv -> scope.launch { toast(sb.act { confront(mv) }) } })
                }
            }
        }
    }
}

@Composable
private fun CreatureLookPanel(onPin: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF1F1914), RoundedCornerShape(8.dp)).padding(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(CreatureLook.style == "pinned", { CreatureLook.style = "pinned" }, label = { Text("Pinned by compass") })
            FilterChip(CreatureLook.style == "screen", { CreatureLook.style = "screen" }, label = { Text("Fixed on screen") })
        }
        TextButton(onClick = onPin) { Text("Place it where I'm facing") }
        Text("Size", style = MaterialTheme.typography.labelSmall, color = Palette.ParchmentDim)
        Slider(CreatureLook.scale, { CreatureLook.scale = it }, valueRange = 0.4f..2f)
        Text("Hover", style = MaterialTheme.typography.labelSmall, color = Palette.ParchmentDim)
        Slider(CreatureLook.bob, { CreatureLook.bob = it }, valueRange = 0f..3f)
        Text("Opacity", style = MaterialTheme.typography.labelSmall, color = Palette.ParchmentDim)
        Slider(CreatureLook.opacity, { CreatureLook.opacity = it }, valueRange = 0.2f..1f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FightPanel(sb: Sandbox, creatureId: String, onMove: (Move) -> Unit) {
    val f = sb.state.fight ?: return
    val c = sb.data.creature(creatureId) ?: return
    val r = sb.rules
    val owned = r.owned()
    Text(c.name + if (f.identified) " · fears the ${sb.data.spell(c.weakness)?.name}" else "", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
    Text("Its strength ${f.integrity}/${f.maxIntegrity} · banish at ${r.banishThreshold(f)} or less", color = Palette.Parchment, style = MaterialTheme.typography.bodySmall)
    LinearProgressIndicator(progress = { f.integrity.toFloat() / f.maxIntegrity }, modifier = Modifier.fillMaxWidth(), color = Palette.Oxblood)
    Text("Your resolve ${f.resolve}/${f.maxResolve}" + (if (f.wardReady) " · watch ready" else "") + (if (f.lanternLit) " · lantern lit" else ""), color = Palette.Parchment, style = MaterialTheme.typography.bodySmall)
    LinearProgressIndicator(progress = { f.resolve.toFloat() / f.maxResolve }, modifier = Modifier.fillMaxWidth(), color = Palette.Verdigris)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AssistChip(onClick = { onMove(Move.Strike) }, label = { Text("Strike") })
        AssistChip(onClick = { onMove(Move.Defend) }, label = { Text("Defend") })
        AssistChip(onClick = { onMove(Move.Identify) }, label = { Text("Identify weakness") })
        sb.data.spells.forEach { s -> AssistChip(onClick = { onMove(Move.Cast(s.id)) }, label = { Text(s.name) }) }
        if ("it.lantern" in owned) AssistChip(onClick = { onMove(Move.Use("it.lantern")) }, label = { Text("Lantern") })
        if ("it.disruptor" in owned) AssistChip(onClick = { onMove(Move.Use("it.disruptor")) }, label = { Text("Disruptor (${f.disruptorCharges})") })
        if ("it.codex" in owned) AssistChip(onClick = { onMove(Move.Use("it.codex")) }, label = { Text("Codex") })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onMove(Move.Banish) }, enabled = f.integrity <= r.banishThreshold(f)) { Text("Banish") }
        OutlinedButton(onClick = { onMove(Move.Retreat) }) { Text("Retreat") }
    }
    sb.state.log.take(3).forEach { Text(it, color = Palette.ParchmentDim, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic) }
}

// Placeholder creatures, drawn in code until Oppy and Hank supply real models.

private fun DrawScope.drawWisp(c: Offset, r: Float, t: Long, a: Float, hit: Float) {
    val pulse = 0.85f + 0.15f * sin(t / 250.0).toFloat()
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF2B0).copy(alpha = a), Color(0xFFFFB347).copy(alpha = a * 0.5f), Color.Transparent), c, r * pulse), r * pulse, c)
    for (k in 0 until 7) {
        val ang = t / 700.0 + k * 0.9
        val p = Offset(c.x + (r * 0.9f * cos(ang)).toFloat(), c.y + (r * 0.5f * sin(ang * 1.3)).toFloat() + k * 6f)
        drawCircle(Color(0xFFFFE08A).copy(alpha = a * 0.6f), 4f + k, p)
    }
    if (hit > 0f) drawCircle(Color.White.copy(alpha = hit * 0.7f), r * 1.1f, c)
}

private fun DrawScope.drawHound(c: Offset, r: Float, t: Long, a: Float, hit: Float) {
    val breathe = 1f + 0.04f * sin(t / 400.0).toFloat()
    val body = Path().apply {
        moveTo(c.x - r * 1.2f, c.y + r * 0.2f)
        cubicTo(c.x - r, c.y - r * 0.6f, c.x + r * 0.2f, c.y - r * 0.7f * breathe, c.x + r * 0.7f, c.y - r * 0.4f)
        lineTo(c.x + r * 1.1f, c.y - r * 0.75f)   // head
        lineTo(c.x + r * 1.25f, c.y - r * 0.45f)
        lineTo(c.x + r * 0.9f, c.y - r * 0.1f)
        lineTo(c.x + r * 0.8f, c.y + r * 0.8f)    // front leg
        lineTo(c.x + r * 0.6f, c.y + r * 0.8f)
        lineTo(c.x + r * 0.5f, c.y + r * 0.2f)
        lineTo(c.x - r * 0.6f, c.y + r * 0.25f)
        lineTo(c.x - r * 0.8f, c.y + r * 0.8f)    // back leg
        lineTo(c.x - r * 1.0f, c.y + r * 0.8f)
        close()
    }
    drawPath(body, Color(0xFF0B0B10).copy(alpha = a * 0.85f))
    drawPath(body, Color(0xFF7FA3FF).copy(alpha = a * 0.6f), style = Stroke(3f))
    val eye = Offset(c.x + r * 1.02f, c.y - r * 0.55f)
    drawCircle(Color(0xFFFF4B3A).copy(alpha = a), 7f, eye)
    drawCircle(Color(0xFFFF4B3A).copy(alpha = a * 0.3f), 18f, eye)
    if (hit > 0f) drawPath(body, Color.White.copy(alpha = hit * 0.6f))
}

private fun DrawScope.drawWraith(c: Offset, r: Float, t: Long, a: Float, hit: Float) {
    val sway = sin(t / 900.0).toFloat() * 10f
    rotate(sway * 0.3f, c) {
        val shroud = Path().apply {
            moveTo(c.x, c.y - r * 1.4f)
            cubicTo(c.x + r * 0.8f, c.y - r * 1.3f, c.x + r * 0.9f, c.y, c.x + r * 0.9f, c.y + r)
            val n = 7
            for (k in n downTo 0) {
                val x = c.x - r * 0.9f + (r * 1.8f) * k / n
                val y = c.y + r + (if (k % 2 == 0) 0f else r * 0.25f) + sin(t / 200.0 + k).toFloat() * 8f
                lineTo(x, y)
            }
            cubicTo(c.x - r * 0.9f, c.y, c.x - r * 0.8f, c.y - r * 1.3f, c.x, c.y - r * 1.4f)
            close()
        }
        drawPath(shroud, Brush.verticalGradient(listOf(Color(0xFFDDE6E8).copy(alpha = a * 0.75f), Color(0xFF4A5A60).copy(alpha = a * 0.25f)), c.y - r * 1.4f, c.y + r * 1.3f))
        translate(0f, 0f) {
            drawCircle(Color.Black.copy(alpha = a), r * 0.1f, Offset(c.x - r * 0.22f, c.y - r * 0.85f))
            drawCircle(Color.Black.copy(alpha = a), r * 0.1f, Offset(c.x + r * 0.22f, c.y - r * 0.85f))
            drawOval(Color.Black.copy(alpha = a * 0.8f), Offset(c.x - r * 0.12f, c.y - r * 0.6f), androidx.compose.ui.geometry.Size(r * 0.24f, r * 0.3f))
        }
        if (hit > 0f) drawPath(shroud, Color.White.copy(alpha = hit * 0.6f))
    }
}
