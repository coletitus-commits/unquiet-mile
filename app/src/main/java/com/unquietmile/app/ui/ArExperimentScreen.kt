package com.unquietmile.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.ArRatings
import com.unquietmile.app.data.ArTestResult
import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.lab.Anchor
import com.unquietmile.app.lab.Anchors
import com.unquietmile.app.lab.ArExperiments
import com.unquietmile.app.lens.LensCameraLayer
import com.unquietmile.app.lens.LensOverlays
import com.unquietmile.app.lens.LensSettings
import com.unquietmile.app.lens.rememberCameraPreview
import com.unquietmile.app.sensors.OrientationReading
import com.unquietmile.app.sensors.OrientationTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Runs one AR Laboratory experiment over the live camera, pinned to a compass direction. */
@Composable
fun ArExperimentScreen(locationId: String?, experimentId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as UnquietApp
    val lifecycleOwner = LocalLifecycleOwner.current
    val repo = rememberRepository()
    val lab = rememberLabDao()
    val scope = rememberCoroutineScope()
    val exp = ArExperiments.byId[experimentId] ?: return onBack()
    val loc by remember(locationId) { locationId?.let { repo.location(it) } ?: flowOf(null) }.collectAsStateWithLifecycle(initialValue = null)
    val photos by remember(locationId) { locationId?.let { repo.photos(it) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val here by rememberCurrentLocation()
    val lensSettings by app.lens.current.collectAsStateWithLifecycle()
    var lensOn by remember { mutableStateOf(true) }

    val tracker = remember { OrientationTracker(context) }
    var o by remember { mutableStateOf<OrientationReading?>(null) }
    var elev by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(here) { here?.let { tracker.updateDeclination(it) } }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            tracker.readings().collect { r -> o = r; elev += 0.25f * (r.cameraElevationDeg - elev) }
        }
    }

    val anchors = remember(loc, photos) { Anchors.forLocation(loc, photos, exp.elevationDeg) }
    var anchorIndex by remember { mutableIntStateOf(0) }
    var pinned by remember { mutableStateOf<Anchor?>(null) }
    // Prefer a marker that suits the experiment (a Rooftop for the gargoyle, a Doorway for the doorway).
    LaunchedEffect(anchors) {
        val want = when (exp.id) { ArExperiments.GARGOYLE -> "roof"; ArExperiments.DOORWAY -> "door"; else -> null }
        val i = want?.let { w -> anchors.indexOfFirst { it.label.lowercase().contains(w) } } ?: -1
        if (i >= 0) anchorIndex = i
    }
    val anchor = pinned ?: anchors.getOrNull(anchorIndex)

    var eventNote by remember { mutableStateOf<String?>(null) }
    var fired by remember { mutableStateOf(false) }
    fun fire(what: String) {
        eventNote = what
        if (!fired) { fired = true; app.audio.onArEvent(exp.id, locationId) }
    }
    var recording by remember { mutableStateOf(false) }

    val preview = rememberCameraPreview()
    val t by produceState(0L) { val s = withFrameMillis { it }; while (true) { value = withFrameMillis { it } - s } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LensCameraLayer(preview, lensSettings, compare = !lensOn)

        if (exp.id == ArExperiments.TRANSITION) {
            TransitionLayer(locationId, photos, o, here, onComplete = { fire("The Victorian scene is fully revealed.") })
        } else if (exp.id == ArExperiments.PRESENCE) {
            PresenceLayer(anchor, o, elev) { fire(it) }
        } else if (exp.id == ArExperiments.SCULPTURE) {
            LivingSculptureLayer(loc, photos, o, elev, here, if (lensOn) lensSettings else LensSettings()) { fire(it) }
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val wPx = with(density) { maxWidth.toPx() }
            val hPx = with(density) { maxHeight.toPx() }
            val pxPerDeg = hPx / Anchors.SCREEN_V_FOV
            val reading = o
            if (anchor != null && reading != null) {
                fun project(dh: Float = 0f, de: Float = 0f): Offset {
                    val dx = Anchors.angleDiff(anchor.headingDeg + dh, reading.cameraHeadingDeg) * pxPerDeg
                    val dy = -((anchor.elevationDeg + de) - elev) * pxPerDeg
                    return Offset(wPx / 2 + dx, hPx / 2 + dy)
                }
                val c = project()
                val inView = abs(c.x - wPx / 2) < wPx * 0.7f && abs(c.y - hPx / 2) < hPx * 0.7f
                val sec = t / 1000f
                when (exp.id) {
                    ArExperiments.ENVELOPE -> {
                        var open by remember { mutableStateOf(false) }
                        Placed(c, 110.dp, 76.dp) {
                            LabEnvelope(Modifier.fillMaxSize().clickable { open = true; fire("Envelope opened.") }, 0.95f + 0.05f * sin(sec * 3f))
                        }
                        if (open) PlaceholderCard("PLACEHOLDER LETTER", "This is test text for the AR Laboratory. A real letter from the story would appear here.") { open = false }
                    }
                    ArExperiments.EVIDENCE -> {
                        val items = listOf(Triple(-20f, -4f, Icons.Filled.Key), Triple(5f, 7f, Icons.Filled.Watch), Triple(24f, -3f, Icons.Filled.Description))
                        var got by remember { mutableStateOf(setOf<Int>()) }
                        items.forEachIndexed { i, (dh, de, icon) ->
                            if (i !in got) {
                                val p = project(dh, de)
                                Placed(p, 64.dp, 64.dp) {
                                    Box(
                                        Modifier.fillMaxSize().background(
                                            Brush.radialGradient(listOf(Palette.Brass.copy(alpha = 0.55f + 0.25f * sin(sec * 4 + i)), Color.Transparent)), CircleShape,
                                        ).clickable {
                                            got = got + i
                                            if (got.size == items.size) fire("All three placeholder clues collected.") else eventNote = "Collected ${got.size} of ${items.size}"
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(icon, "Clue", tint = Palette.Parchment, modifier = Modifier.size(34.dp)) }
                                }
                            }
                        }
                    }
                    ArExperiments.LANTERN -> {
                        val flick = 0.85f + 0.1f * sin(sec * 9f) + 0.05f * sin(sec * 23f)
                        Canvas(Modifier.fillMaxSize()) {
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB347).copy(alpha = 0.38f * flick), Color.Transparent), c, size.minDimension * 0.55f), size.minDimension * 0.55f, c)
                        }
                        Placed(c, 70.dp, 120.dp) { Lantern(flick) }
                        if (inView) LaunchedEffect(Unit) { fire("Lantern lit.") }
                    }
                    ArExperiments.GHOST -> {
                        // 2 s in, 5 s hold, 2 s out, 3 s gone.
                        val cyc = sec % 12f
                        val a = when { cyc < 2 -> cyc / 2; cyc < 7 -> 1f; cyc < 9 -> (9 - cyc) / 2; else -> 0f } * 0.7f
                        val sway = sin(sec * 0.9f) * 4f
                        Placed(project(sway, 0f), 120.dp, 260.dp) { Ghost(Modifier.fillMaxSize().alpha(a)) }
                        if (inView && a > 0.6f) LaunchedEffect(Unit) { fire("The figure appeared.") }
                    }
                    ArExperiments.GARGOYLE -> {
                        Placed(c, 170.dp, 150.dp) { Gargoyle(0.6f + 0.4f * sin(sec * 2f)) }
                        if (inView) LaunchedEffect(Unit) { delay(1500); fire("The gargoyle was seen.") }
                    }
                    ArExperiments.DOORWAY -> {
                        val glow = remember { Animatable(0f) }
                        var opened by remember { mutableStateOf(false) }
                        LaunchedEffect(opened) { glow.animateTo(if (opened) 1f else 0f, tween(1800, easing = LinearEasing)) }
                        Placed(c, 130.dp, 220.dp) {
                            Doorway(Modifier.fillMaxSize().clickable { opened = !opened; if (opened) fire("The doorway opened.") }, glow.value, 0.6f + 0.4f * sin(sec * 2.5f))
                        }
                    }
                    ArExperiments.ENVIRONMENT -> {
                        LensOverlays(LensSettings(fog = 0.8f))
                        Canvas(Modifier.fillMaxSize()) {
                            repeat(7) { i ->
                                val ang = sec * (0.35f + i * 0.04f) + i * 0.9f
                                val p = project(cos(ang) * (12f + i * 2f), 8f + sin(ang * 1.3f) * 4f + i)
                                val flap = sin(sec * 9f + i) * 7f
                                val path = Path().apply {
                                    moveTo(p.x - 18f, p.y - flap); quadraticTo(p.x - 8f, p.y - 4f, p.x, p.y)
                                    quadraticTo(p.x + 8f, p.y - 4f, p.x + 18f, p.y - flap)
                                }
                                drawPath(path, Color(0xFF0C0A08), style = Stroke(width = 5f))
                            }
                        }
                        LaunchedEffect(Unit) { delay(1000); fire("Crows circling.") }
                    }
                }
                if (!inView) {
                    val dh = Anchors.angleDiff(anchor.headingDeg, reading.cameraHeadingDeg)
                    val de = anchor.elevationDeg - elev
                    val hint = if (abs(dh) > 15) "Turn ${if (dh > 0) "right" else "left"} ${abs(dh).roundToInt()}°" else "Tilt ${if (de > 0) "up" else "down"}"
                    Text(hint, color = Color.White, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(exp.name, color = Palette.Brass, fontSize = 18.sp)
                    Text(loc?.realName ?: "No place", color = Color.White, fontSize = 12.sp)
                }
                FilterChip(
                    selected = lensOn, onClick = { lensOn = !lensOn }, label = { Text("Lens") },
                    colors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.45f), labelColor = Color.White),
                )
            }
            if (exp.id != ArExperiments.TRANSITION && exp.id != ArExperiments.SCULPTURE) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    anchors.forEachIndexed { i, a ->
                        FilterChip(
                            selected = pinned == null && anchorIndex == i, onClick = { pinned = null; anchorIndex = i }, label = { Text(a.label) },
                            colors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.45f), labelColor = Color.White),
                        )
                    }
                    FilterChip(
                        selected = pinned != null,
                        onClick = { o?.let { pinned = Anchor("Pinned", it.cameraHeadingDeg, elev) } },
                        label = { Text(if (pinned != null) "Pinned here (tap to re-pin)" else "Pin here") },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.45f), labelColor = Color.White),
                    )
                }
                if (anchor == null) {
                    Text("Point the camera where it should appear and tap \"Pin here\".", color = Color.White,
                        modifier = Modifier.padding(12.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(8.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            eventNote?.let {
                Text(it, color = Palette.Parchment, modifier = Modifier.align(Alignment.CenterHorizontally)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                Button(onClick = { recording = true }) { Text("Record result") }
            }
        }
    }

    if (recording) {
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { recording = false },
            title = { Text("How did ${exp.name.lowercase()} hold up?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, minLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ArRatings.all.forEach { r ->
                            OutlinedButton(onClick = {
                                val reading = o; val h = here
                                scope.launch {
                                    lab.upsertArTest(
                                        ArTestResult(
                                            id = UUID.randomUUID().toString(), locationId = locationId, experiment = exp.id, rating = r,
                                            notes = notes.trim(), testedAt = System.currentTimeMillis(),
                                            latitude = h?.latitude, longitude = h?.longitude, accuracyM = h?.accuracy,
                                            headingDeg = reading?.cameraHeadingDeg, elevationDeg = reading?.cameraElevationDeg,
                                        )
                                    )
                                }
                                recording = false; eventNote = "Recorded: ${ArRatings.label(r)}"
                            }) { Text(ArRatings.label(r), color = ratingColor(r)) }
                        }
                    }
                    Text("Works = steady and convincing. Shaky = drifts or jitters. Fails = unusable here.", fontSize = 12.sp)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { recording = false }) { Text("Cancel") } },
        )
    }
}

/** Places a fixed-size box centred on a screen point. */
@Composable
private fun Placed(center: Offset, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    Box(Modifier.offset { IntOffset((center.x - w.toPx() / 2).roundToInt(), (center.y - h.toPx() / 2).roundToInt()) }.size(w, h)) { content() }
}

@Composable
private fun PlaceholderCard(title: String, body: String, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp).background(Palette.Parchment, RoundedCornerShape(6.dp)).padding(20.dp)) {
            Text(title, color = Palette.Ink, fontSize = 18.sp)
            Spacer(Modifier.size(8.dp))
            Text(body, color = Palette.Ink, fontSize = 15.sp)
            Spacer(Modifier.size(8.dp))
            Text("Tap to close", color = Palette.BrassDim, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun LabEnvelope(modifier: Modifier, scale: Float) {
    Canvas(modifier) {
        val w = size.width * scale; val h = size.height * scale
        val left = (size.width - w) / 2; val top = (size.height - h) / 2
        drawRect(Color(0x55C9A45C), Offset(left - 6, top - 6), Size(w + 12, h + 12))
        drawRect(Color(0xFFE8DCC0), Offset(left, top), Size(w, h))
        val flap = Path().apply { moveTo(left, top); lineTo(left + w / 2, top + h * 0.55f); lineTo(left + w, top) }
        drawPath(flap, Color(0xFF8E7A5A), style = Stroke(width = 3f))
        drawCircle(Color(0xFF8E2B2B), radius = h * 0.13f, center = Offset(left + w / 2, top + h * 0.55f))
    }
}

@Composable
internal fun Lantern(flick: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val iron = Color(0xFF1B1712)
        drawCircle(iron, radius = w * 0.12f, center = Offset(w / 2, h * 0.06f), style = Stroke(width = 4f))
        drawPath(Path().apply { moveTo(w * 0.2f, h * 0.22f); lineTo(w * 0.5f, h * 0.1f); lineTo(w * 0.8f, h * 0.22f); close() }, iron)
        drawRect(Color(0xFFFFD27F).copy(alpha = 0.35f + 0.25f * flick), Offset(w * 0.22f, h * 0.22f), Size(w * 0.56f, h * 0.6f))
        drawOval(
            Brush.radialGradient(listOf(Color(0xFFFFF2C0), Color(0xFFFF9A2E), Color.Transparent)),
            Offset(w * 0.38f, h * (0.42f + 0.03f * (1 - flick))), Size(w * 0.24f, h * 0.3f * flick),
        )
        for (x in listOf(0.22f, 0.5f, 0.78f)) drawLine(iron, Offset(w * x, h * 0.22f), Offset(w * x, h * 0.82f), strokeWidth = 4f)
        drawRect(iron, Offset(w * 0.15f, h * 0.82f), Size(w * 0.7f, h * 0.08f))
    }
}

@Composable
private fun Ghost(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val mist = Color(0xFFDDE3E6)
        drawOval(Brush.radialGradient(listOf(mist.copy(alpha = 0.8f), mist.copy(alpha = 0f))), Offset(w * 0.3f, 0f), Size(w * 0.4f, h * 0.2f))
        val body = Path().apply {
            moveTo(w * 0.5f, h * 0.15f)
            cubicTo(w * 0.95f, h * 0.3f, w * 0.85f, h * 0.7f, w * 0.9f, h * 0.98f)
            lineTo(w * 0.1f, h * 0.98f)
            cubicTo(w * 0.15f, h * 0.7f, w * 0.05f, h * 0.3f, w * 0.5f, h * 0.15f)
            close()
        }
        drawPath(body, Brush.verticalGradient(listOf(mist.copy(alpha = 0.7f), mist.copy(alpha = 0f))))
        drawCircle(Color(0xFF0E0C0A).copy(alpha = 0.6f), radius = w * 0.04f, center = Offset(w * 0.43f, h * 0.09f))
        drawCircle(Color(0xFF0E0C0A).copy(alpha = 0.6f), radius = w * 0.04f, center = Offset(w * 0.57f, h * 0.09f))
    }
}

@Composable
private fun Gargoyle(eyes: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val stone = Brush.verticalGradient(listOf(Color(0xFF6B675F), Color(0xFF2E2B27)))
        // Wings
        drawPath(Path().apply { moveTo(w * 0.42f, h * 0.45f); lineTo(w * 0.02f, h * 0.08f); lineTo(w * 0.12f, h * 0.5f); lineTo(w * 0.3f, h * 0.62f); close() }, stone)
        drawPath(Path().apply { moveTo(w * 0.58f, h * 0.45f); lineTo(w * 0.98f, h * 0.08f); lineTo(w * 0.88f, h * 0.5f); lineTo(w * 0.7f, h * 0.62f); close() }, stone)
        // Crouched body and plinth
        drawOval(stone, Offset(w * 0.3f, h * 0.38f), Size(w * 0.4f, h * 0.45f))
        drawRect(Color(0xFF3A3631), Offset(w * 0.2f, h * 0.84f), Size(w * 0.6f, h * 0.16f))
        // Head, horns, eyes
        drawCircle(stone, radius = w * 0.11f, center = Offset(w * 0.5f, h * 0.33f))
        drawPath(Path().apply { moveTo(w * 0.42f, h * 0.27f); lineTo(w * 0.36f, h * 0.1f); lineTo(w * 0.46f, h * 0.24f); close() }, Color(0xFF4A463F))
        drawPath(Path().apply { moveTo(w * 0.58f, h * 0.27f); lineTo(w * 0.64f, h * 0.1f); lineTo(w * 0.54f, h * 0.24f); close() }, Color(0xFF4A463F))
        drawCircle(Color(0xFFE04A2A).copy(alpha = eyes), radius = w * 0.018f, center = Offset(w * 0.46f, h * 0.32f))
        drawCircle(Color(0xFFE04A2A).copy(alpha = eyes), radius = w * 0.018f, center = Offset(w * 0.54f, h * 0.32f))
    }
}

@Composable
private fun Doorway(modifier: Modifier, open: Float, pulse: Float) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val arch = Path().apply {
            moveTo(w * 0.15f, h); lineTo(w * 0.15f, h * 0.3f)
            cubicTo(w * 0.15f, h * 0.02f, w * 0.85f, h * 0.02f, w * 0.85f, h * 0.3f)
            lineTo(w * 0.85f, h); close()
        }
        drawPath(arch, Brush.verticalGradient(listOf(Color(0xFFFFE2A0).copy(alpha = 0.85f * open), Color(0xFFFF9A40).copy(alpha = 0.6f * open))))
        if (open < 1f) drawPath(arch, Color(0xFF0B0907).copy(alpha = 0.75f * (1 - open)))
        drawPath(arch, Palette.Brass.copy(alpha = 0.5f + 0.4f * pulse), style = Stroke(width = 6f))
    }
}

/** Victorian artwork faded over the live camera, with advice for standing where the original was taken. */
@Composable
private fun TransitionLayer(
    locationId: String?, photos: List<com.unquietmile.app.data.SurveyPhoto>, o: OrientationReading?, here: android.location.Location?,
    onComplete: () -> Unit,
) {
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val states = photos.filter { it.kind == PhotoKinds.VICTORIAN }
    val reference = photos.firstOrNull { it.kind == PhotoKinds.REFERENCE && it.headingDeg != null }
    var stateIndex by remember { mutableIntStateOf(0) }
    val alpha = remember { Animatable(0f) }
    Box(Modifier.fillMaxSize()) {
        val art = states.getOrNull(stateIndex)
        if (art != null) {
            AsyncImage(repo.mediaFile(art.fileName), "Victorian artwork", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(alpha.value))
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp, start = 12.dp, end = 12.dp).fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).padding(10.dp)) {
            if (locationId == null || states.isEmpty()) {
                Text("Choose a place that has Victorian artwork attached (Survey > place > Victorian artwork).", color = Color.White)
                return@Column
            }
            if (reference != null) {
                AlignmentAdvice.lines(reference, o, here).forEach { l ->
                    Text((if (l.ok) "✓ " else "• ") + l.text, color = if (l.ok) Palette.Verdigris else Color.White, fontSize = 13.sp)
                }
            }
            if (states.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    states.forEachIndexed { i, p ->
                        FilterChip(selected = i == stateIndex, onClick = { stateIndex = i }, label = { Text(p.caption.ifBlank { "State ${i + 1}" }) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(value = alpha.value, onValueChange = { v -> scope.launch { alpha.snapTo(v) } }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    scope.launch {
                        val target = if (alpha.value > 0.5f) 0f else 1f
                        alpha.animateTo(target, tween(3500))
                        if (target == 1f) onComplete()
                    }
                }) { Text(if (alpha.value > 0.5f) "Fade out" else "Fade in") }
            }
        }
    }
}
