package com.unquietmile.app.field.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.opengl.GLSurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.unquietmile.app.field.Action
import com.unquietmile.app.field.Effect
import com.unquietmile.app.field.Kind
import com.unquietmile.app.field.MotionGuard
import com.unquietmile.app.field.TestDialogue
import com.unquietmile.app.field.Tool
import com.unquietmile.app.field.ar.EntityView
import com.unquietmile.app.field.ar.FieldCommand
import com.unquietmile.app.field.ar.FieldController
import com.unquietmile.app.field.ar.FieldRenderer
import com.unquietmile.app.field.ar.FieldSnapshot
import com.unquietmile.app.ui.Palette
import kotlinx.coroutines.delay
import kotlin.math.hypot

class FieldViewModel(app: Application) : AndroidViewModel(app) {
    val ctl = FieldController(app)
    override fun onCleared() { ctl.close() }
}

private sealed interface Panel {
    data class Thing(val id: Int) : Panel
    data class Talk(val id: Int, val node: String) : Panel
    data object Kit : Panel
    data object Journal : Panel
    data object Dev : Panel
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * The Field: the live AR camera as the main game screen. The Spectacles switch between
 * ordinary reality and the Veil, the lantern lights things in the dark, and anything placed
 * can be tapped. Map, journal and equipment are one tap away.
 */
@Composable
fun FieldScreen(onHome: () -> Unit, onMap: () -> Unit, onJournal: () -> Unit) {
    val context = LocalContext.current
    val vm: FieldViewModel = viewModel()
    val ctl = vm.ctl
    val lifecycleOwner = LocalLifecycleOwner.current
    var start by remember { mutableStateOf<FieldController.Start?>(null) }

    val glView = remember {
        GLSurfaceView(context).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(FieldRenderer(ctl))
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner) {
        var running = false
        fun resume() {
            val activity = context.activity() ?: return
            val r = ctl.ensureSession(activity)
            start = r
            if (r is FieldController.Start.Ready && !running) {
                try {
                    ctl.session?.resume()
                    glView.onResume()
                    ctl.audio.start()
                    running = true
                } catch (e: CameraNotAvailableException) {
                    start = FieldController.Start.Failed("The camera is busy. Close other camera apps and try again.")
                } catch (e: Exception) {
                    start = FieldController.Start.Failed("AR could not start: ${e.message}")
                }
            }
        }
        fun pause() {
            if (!running) return
            running = false
            glView.onPause()
            ctl.session?.pause()
            ctl.audio.stop()
        }
        val observer = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> resume()
                Lifecycle.Event.ON_PAUSE -> pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pause()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val s = start) {
            is FieldController.Start.Failed -> Unavailable(s.message, onHome)
            FieldController.Start.Installing -> Unavailable("Installing Google Play Services for AR… Come back here once it's done.", onHome)
            else -> {
                AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())
                FieldOverlay(ctl, onHome, onMap, onJournal)
            }
        }
    }
}

@Composable
private fun Unavailable(message: String, onHome: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("The live camera isn't available", style = MaterialTheme.typography.titleLarge, color = Palette.Parchment, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(message, color = Palette.ParchmentDim, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onHome) { Text("Go to the rest of the app") }
    }
}

@Composable
private fun FieldOverlay(ctl: FieldController, onHome: () -> Unit, onMap: () -> Unit, onJournal: () -> Unit) {
    val snap by ctl.snapshot.collectAsState()
    val world = ctl.world
    val haptics = LocalHapticFeedback.current
    var panel by remember { mutableStateOf<Panel?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastSerial by remember { mutableIntStateOf(0) }
    var showDebug by remember { mutableStateOf(false) }
    var beamR by remember { mutableFloatStateOf(ctl.beamR) }

    fun say(text: String?) { if (text != null) { toast = text; toastSerial++ } }

    LaunchedEffect(snap.noticeSerial) {
        if (snap.noticeSerial > 0) {
            say(synchronized(world) { world.lastNotice })
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    LaunchedEffect(toastSerial) { if (toast != null) { delay(4500); toast = null } }
    LaunchedEffect(snap.interruptions) {
        if (snap.interruptions > 0 && (panel is Panel.Thing || panel is Panel.Talk)) panel = null
    }

    val veilAnim by animateFloatAsState(if (snap.veilOn) 1f else 0f, tween(1400), label = "spectacles")

    fun toggleVeil() {
        val (refusal, empty) = synchronized(world) { world.setVeil(!world.veilOn) to (world.veilOn && world.entities.isEmpty()) }
        // First time through the Veil with nothing placed yet: bring in the test set so there's something to find.
        if (refusal == null && empty && ctl.commands.isEmpty()) ctl.commands.add(FieldCommand.SpawnTestSet)
        if (refusal != null) say(refusal) else haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!snap.veilOn && refusal == null) panel = if (panel is Panel.Kit) panel else null
    }
    fun toggleLantern() {
        val refusal = synchronized(world) { world.setLantern(!world.lantern) }
        if (refusal != null) say(refusal) else { ctl.beamX = 0.5f; ctl.beamY = 0.45f }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Taps pick things; a drag moves the lantern beam.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { off ->
                        val s = ctl.snapshot.value
                        val hit = s.visible
                            .map { it to hypot(it.x - off.x, it.y - off.y) }
                            .filter { (v, d) -> d < v.radius * 1.1f }
                            .minByOrNull { it.second }?.first
                        if (hit != null) panel = Panel.Thing(hit.id)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        if (ctl.snapshot.value.lantern) {
                            change.consume()
                            ctl.beamX = (ctl.beamX + drag.x / size.width).coerceIn(0.05f, 0.95f)
                            ctl.beamY = (ctl.beamY + drag.y / size.height).coerceIn(0.08f, 0.9f)
                        }
                    }
                },
        )

        SpectaclesOverlay(veilAnim)
        Reticle(snap, Modifier.align(Alignment.Center))

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar(snap, onHome, onMap, onJournalPanel = { panel = Panel.Journal })
            AnimatedVisibility(toast != null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    toast ?: "",
                    color = Palette.Parchment,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
                        .background(Color(0xCC14110E), RoundedCornerShape(10.dp))
                        .border(1.dp, Palette.BrassDim, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                )
            }
            if (showDebug) DebugReadout(snap)
            Spacer(Modifier.weight(1f))
            if (panel == null) InstrumentDock(
                snap = snap,
                tool = synchronized(world) { world.tool },
                onSpectacles = ::toggleVeil,
                onLantern = ::toggleLantern,
                onKit = { panel = Panel.Kit },
                onDev = { panel = Panel.Dev },
            )
        }

        AnimatedVisibility(
            panel != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            PanelSheet(maxHeight = maxHeight * 0.58f, onClose = { panel = null }) {
                when (val p = panel) {
                    is Panel.Thing -> ThingPanel(ctl, p.id, onTalk = { panel = Panel.Talk(p.id, "start") }, onGone = { panel = null })
                    is Panel.Talk -> TalkPanel(ctl, p, onNext = { next -> panel = if (next == null) Panel.Thing(p.id) else p.copy(node = next) })
                    Panel.Kit -> KitPanel(ctl, snap, onSpectacles = ::toggleVeil, onLantern = ::toggleLantern)
                    Panel.Journal -> JournalPanel(ctl, onJournal)
                    Panel.Dev -> DevPanel(ctl, showDebug, { showDebug = it }, beamR, { beamR = it; ctl.beamR = it }, onDone = { say(it); panel = null })
                    null -> Unit
                }
            }
        }
    }
}

// -------------------------------------------------------------------- HUD pieces

@Composable
private fun TopBar(snap: FieldSnapshot, onHome: () -> Unit, onMap: () -> Unit, onJournalPanel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        HudIcon(Icons.Filled.Home, "Home", onHome)
        Spacer(Modifier.width(6.dp))
        val (label, colour) = when {
            !snap.tracking -> (snap.trackingHint ?: "Finding your bearings…") to Palette.ParchmentDim
            snap.motion == MotionGuard.State.WALKING -> "Walking. The Veil stays shut." to Palette.Amber
            snap.veilOn -> (if (snap.lantern) "The Veil · lantern lit" else "The Veil") to Palette.Verdigris
            snap.motion == MotionGuard.State.STILL -> "Ordinary reality · standing still" to Palette.Parchment
            else -> "Ordinary reality · hold still a moment" to Palette.ParchmentDim
        }
        Text(
            label, color = colour, fontSize = 13.sp, maxLines = 2,
            modifier = Modifier.weight(1f).background(Color(0xAA14110E), RoundedCornerShape(16.dp))
                .border(1.dp, Palette.BrassDim.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
        Spacer(Modifier.width(6.dp))
        HudIcon(Icons.Filled.Map, "Map", onMap)
        HudIcon(Icons.Filled.AutoStories, "Journal", onJournalPanel)
    }
}

@Composable
private fun HudIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp).background(Color(0xAA14110E), CircleShape).border(1.dp, Palette.BrassDim, CircleShape)) {
        Icon(icon, contentDescription = label, tint = Palette.Brass)
    }
}

@Composable
private fun DebugReadout(s: FieldSnapshot) {
    Text(
        "tracking ${s.tracking} · surfaces ${s.surfaces} · ${"%.2f".format(s.speed)} m/s ${s.motion}\n" +
            "veil ${"%.2f".format(s.veil)} · things ${s.things} · on screen ${s.visible.size} · queued ${s.queued}",
        fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color(0xFFB4E0D0),
        modifier = Modifier.padding(horizontal = 12.dp).background(Color(0x99000000)).padding(6.dp),
    )
}

@Composable
private fun Reticle(snap: FieldSnapshot, modifier: Modifier) {
    val w = snap.width / 2f; val h = snap.height / 2f
    val near = snap.visible.filter { hypot(it.x - w, it.y - h) < it.radius }.minByOrNull { it.distance }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(34.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val col = if (near != null) Palette.Amber else Palette.Brass.copy(alpha = 0.55f)
            drawCircle(col, radius = size.minDimension / 2 - 2f, center = c, style = Stroke(2.5f))
            for (i in 0 until 4) {
                val a = Math.toRadians(i * 90.0)
                val r1 = size.minDimension / 2 - 2f
                val r2 = r1 - 7f
                drawLine(col, c + Offset((r1 * Math.cos(a)).toFloat(), (r1 * Math.sin(a)).toFloat()), c + Offset((r2 * Math.cos(a)).toFloat(), (r2 * Math.sin(a)).toFloat()), 2.5f)
            }
        }
        if (near != null) {
            Text(
                "${near.kind.title} · tap it", color = Palette.Parchment, fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp).background(Color(0xAA14110E), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** The Victorian spectacles dropping into view, then swelling past the edges as the Veil opens. */
@Composable
private fun SpectaclesOverlay(p: Float) {
    if (p <= 0.001f || p >= 0.999f) return
    Canvas(Modifier.fillMaxSize()) {
        val a = (p / 0.5f).coerceIn(0f, 1f)
        val b = ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)
        val ease = 1f - (1f - a) * (1f - a)
        val grow = 1f + 5f * b * b
        val cy = -size.height * 0.35f + (size.height * 0.8f) * ease
        val r = size.width * 0.21f * grow
        val dx = size.width * 0.24f * grow
        val rim = 9.dp.toPx() * (1f + b)
        val fade = 1f - b * b
        val brass = Brush.linearGradient(listOf(Color(0xFFE6C77E), Color(0xFF8C6A2E), Color(0xFFD4AF62)))
        for (side in listOf(-1f, 1f)) {
            val c = Offset(size.width / 2 + side * dx, cy)
            drawCircle(Color(0xFF2A4A5A).copy(alpha = 0.35f * fade), radius = r, center = c)
            drawCircle(Color.White.copy(alpha = 0.10f * fade), radius = r * 0.35f, center = c + Offset(-r * 0.35f, -r * 0.35f))
            drawCircle(brass, radius = r, center = c, style = Stroke(rim), alpha = fade)
            // Temple arm, up and away.
            drawLine(brass, c + Offset(side * r, 0f), c + Offset(side * (r + size.width * 0.3f), -size.height * 0.25f), rim * 0.6f, alpha = fade)
        }
        // Bridge between the lenses.
        val l = Offset(size.width / 2 - dx + r, cy)
        val rr = Offset(size.width / 2 + dx - r, cy)
        if (rr.x > l.x) {
            drawArc(brass, 200f, 140f, false, topLeft = Offset(l.x, cy - (rr.x - l.x) * 0.35f), size = Size(rr.x - l.x, (rr.x - l.x) * 0.7f), style = Stroke(rim * 0.7f), alpha = fade)
        }
    }
}

@Composable
private fun InstrumentDock(
    snap: FieldSnapshot,
    tool: Tool,
    onSpectacles: () -> Unit,
    onLantern: () -> Unit,
    onKit: () -> Unit,
    onDev: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!snap.veilOn) {
            Text(
                "Stand still somewhere safe, then put on the Spectacles.",
                color = Palette.ParchmentDim, fontSize = 12.sp, fontStyle = FontStyle.Italic,
                modifier = Modifier.background(Color(0x8814110E), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Instrument("Kit", tool.title.substringAfterLast(' '), 58.dp, active = tool != Tool.NONE, onClick = onKit) { drawKit(it) }
            Instrument("Spectacles", if (snap.veilOn) "Remove" else "Wear", 84.dp, active = snap.veilOn, onClick = onSpectacles) { drawSpectacles(it) }
            Instrument("Lantern", if (snap.lantern) "Lit" else "Dark", 66.dp, active = snap.lantern, enabled = snap.veilOn, onClick = onLantern) { drawLantern(it, snap.lantern) }
            Instrument("Dev", "Spawn", 46.dp, active = false, onClick = onDev) { drawWrench(it) }
        }
    }
}

@Composable
private fun Instrument(
    name: String,
    state: String,
    diameter: androidx.compose.ui.unit.Dp,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: DrawScope.(Color) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(diameter).clickable(onClick = onClick)) {
            val c = center
            val r = size.minDimension / 2
            drawCircle(Brush.radialGradient(listOf(Color(0xFF3A2E20), Color(0xFF14110E)), c, r), r, c)
            drawCircle(Brush.sweepGradient(listOf(Color(0xFFE6C77E), Color(0xFF7A5A26), Color(0xFFD9B566), Color(0xFF6E5020), Color(0xFFE6C77E)), c), r - 2f, c, style = Stroke(r * 0.12f))
            if (active) drawCircle(Palette.Amber.copy(alpha = 0.35f), r * 0.78f, c)
            icon(if (!enabled) Palette.BrassDim.copy(alpha = 0.5f) else if (active) Color(0xFFFFE2A0) else Palette.Brass)
        }
        Text(name, color = Palette.Parchment, fontSize = 11.sp)
        Text(state, color = Palette.ParchmentDim, fontSize = 10.sp)
    }
}

private fun DrawScope.drawSpectacles(col: Color) {
    val r = size.minDimension * 0.17f
    val cy = size.height * 0.52f
    val l = Offset(size.width * 0.31f, cy); val rr = Offset(size.width * 0.69f, cy)
    val sw = size.minDimension * 0.05f
    drawCircle(col, r, l, style = Stroke(sw)); drawCircle(col, r, rr, style = Stroke(sw))
    drawArc(col, 200f, 140f, false, topLeft = Offset(l.x + r - 2f, cy - r * 0.5f), size = Size(rr.x - l.x - 2 * r + 4f, r), style = Stroke(sw))
}

private fun DrawScope.drawLantern(col: Color, lit: Boolean) {
    val w = size.width; val h = size.height
    val sw = size.minDimension * 0.05f
    if (lit) drawCircle(Brush.radialGradient(listOf(Color(0xCCFFD27A), Color(0x00FFD27A)), Offset(w / 2, h * 0.55f), w * 0.3f), w * 0.3f, Offset(w / 2, h * 0.55f))
    drawArc(col, 180f, 180f, false, topLeft = Offset(w * 0.4f, h * 0.18f), size = Size(w * 0.2f, h * 0.16f), style = Stroke(sw))
    drawRoundRect(col, topLeft = Offset(w * 0.34f, h * 0.32f), size = Size(w * 0.32f, h * 0.42f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f), style = Stroke(sw))
    drawLine(col, Offset(w * 0.5f, h * 0.32f), Offset(w * 0.5f, h * 0.74f), sw * 0.6f)
    drawLine(col, Offset(w * 0.3f, h * 0.74f), Offset(w * 0.7f, h * 0.74f), sw)
    drawOval(if (lit) Color(0xFFFFC85A) else col.copy(alpha = 0.5f), topLeft = Offset(w * 0.45f, h * 0.45f), size = Size(w * 0.1f, h * 0.16f))
}

private fun DrawScope.drawKit(col: Color) {
    val w = size.width; val h = size.height
    val sw = size.minDimension * 0.05f
    drawRoundRect(col, topLeft = Offset(w * 0.28f, h * 0.36f), size = Size(w * 0.44f, h * 0.36f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f), style = Stroke(sw))
    drawArc(col, 180f, 180f, false, topLeft = Offset(w * 0.4f, h * 0.26f), size = Size(w * 0.2f, h * 0.2f), style = Stroke(sw))
    drawLine(col, Offset(w * 0.28f, h * 0.5f), Offset(w * 0.72f, h * 0.5f), sw * 0.7f)
}

private fun DrawScope.drawWrench(col: Color) {
    val w = size.width; val h = size.height
    val sw = size.minDimension * 0.08f
    drawLine(col, Offset(w * 0.35f, h * 0.65f), Offset(w * 0.6f, h * 0.4f), sw)
    drawCircle(col, w * 0.11f, Offset(w * 0.64f, h * 0.36f), style = Stroke(sw * 0.8f))
}

// -------------------------------------------------------------------- panels

@Composable
private fun PanelSheet(maxHeight: androidx.compose.ui.unit.Dp, onClose: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        color = Color(0xF21F1914),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight).border(1.dp, Palette.BrassDim, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)),
    ) {
        Box {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp)) { content() }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Filled.Close, "Close", tint = Palette.BrassDim) }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, color = Palette.Brass, modifier = Modifier.padding(end = 40.dp))

@Composable
private fun Small(text: String, color: Color = Palette.ParchmentDim) = Text(text, color = color, fontSize = 13.sp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThingPanel(ctl: FieldController, id: Int, onTalk: () -> Unit, onGone: () -> Unit) {
    val world = ctl.world
    var result by remember(id) { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(id) { while (true) { delay(400); tick++ } }
    val info = remember(tick, result) {
        synchronized(world) {
            val e = world.entities.firstOrNull { it.id == id }
            if (e == null || !world.interactable(e)) null
            else Triple(e.kind, world.actionsFor(e), world.tool)
        }
    }
    if (info == null) {
        Heading("Gone")
        Small(result ?: "It isn't there any more, or the Veil has closed.")
        LaunchedEffect(Unit) { delay(2500); onGone() }
        return
    }
    val (kind, actions, tool) = info
    Heading(kind.title)
    Small(kind.blurb)
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in actions) {
            val label = if (a == Action.USE_TOOL) "Use ${tool.title.lowercase()}" else a.label
            OutlinedButton(onClick = {
                val out = synchronized(world) {
                    val e = world.entities.firstOrNull { it.id == id } ?: return@synchronized null
                    world.perform(e, a)
                }
                if (out != null) {
                    result = out.text
                    if (a == Action.COLLECT) ctl.saveSatchel()
                    if (out.opensDialogue) onTalk()
                }
            }) { Text(label) }
        }
    }
    if (result != null) {
        Spacer(Modifier.height(12.dp))
        Text(result!!, color = Palette.Parchment, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TalkPanel(ctl: FieldController, p: Panel.Talk, onNext: (String?) -> Unit) {
    val kind = synchronized(ctl.world) { ctl.world.entities.firstOrNull { it.id == p.id }?.kind }
    val line = kind?.let { TestDialogue.treeFor(it)?.get(p.node) }
    if (line == null) { Heading("Silence"); Small("It has nothing more to say."); return }
    Heading(line.speaker)
    Spacer(Modifier.height(6.dp))
    Text("“${line.text}”", color = Palette.Parchment, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Serif)
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, next) in line.choices) {
            OutlinedButton(onClick = { onNext(next) }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        }
    }
}

@Composable
private fun KitPanel(ctl: FieldController, snap: FieldSnapshot, onSpectacles: () -> Unit, onLantern: () -> Unit) {
    val world = ctl.world
    var tool by remember { mutableStateOf(synchronized(world) { world.tool }) }
    Heading("Equipment")
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Penumbral Spectacles", color = Palette.Parchment, modifier = Modifier.weight(1f))
        Switch(checked = snap.veilOn, onCheckedChange = { onSpectacles() })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Storm lantern", color = Palette.Parchment)
            Small("Darkens the Veil and lights what you point at. Drag to move the beam.")
        }
        Switch(checked = snap.lantern, enabled = snap.veilOn, onCheckedChange = { onLantern() })
    }
    Spacer(Modifier.height(12.dp))
    Text("In hand", color = Palette.Brass)
    for (t in Tool.entries) {
        Row(
            Modifier.fillMaxWidth().clickable { tool = t; synchronized(world) { world.tool = t } }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(14.dp).border(2.dp, Palette.Brass, CircleShape).background(if (tool == t) Palette.Brass else Color.Transparent, CircleShape))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(t.title, color = Palette.Parchment)
                Small(t.note)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Small("Tap a creature or object, then \"Use\" to try what's in hand on it.")
}

@Composable
private fun JournalPanel(ctl: FieldController, onJournal: () -> Unit) {
    val (items, log) = synchronized(ctl.world) { ctl.world.satchel.toList() to ctl.world.log.toList() }
    Heading("Field journal")
    Spacer(Modifier.height(6.dp))
    Text("Satchel (${items.size})", color = Palette.Brass)
    if (items.isEmpty()) Small("Nothing collected yet.") else items.forEach { Small("• $it", Palette.Parchment) }
    Spacer(Modifier.height(10.dp))
    Text("This outing", color = Palette.Brass)
    if (log.isEmpty()) Small("Nothing noted yet.") else log.take(25).forEach { Small("• $it") }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = onJournal) { Text("Open the full journal") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DevPanel(
    ctl: FieldController,
    showDebug: Boolean,
    setDebug: (Boolean) -> Unit,
    beamR: Float,
    setBeamR: (Float) -> Unit,
    onDone: (String) -> Unit,
) {
    val world = ctl.world
    Heading("Developer testing")
    Small("Things only show in the Veil. Spawns wait until the camera has found its footing.")
    Spacer(Modifier.height(10.dp))
    Button(
        onClick = { ctl.commands.add(FieldCommand.SpawnTestSet); onDone("Placed the five test objects around you. Put on the Spectacles and look about. Two are hidden until the lantern finds them.") },
        colors = ButtonDefaults.buttonColors(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Spawn the five test objects around me") }
    Spacer(Modifier.height(12.dp))
    Text("Spawn where I'm pointing", color = Palette.Brass)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (k in Kind.entries) {
            FilterChip(selected = false, onClick = { ctl.commands.add(FieldCommand.SpawnAhead(k)); onDone("Placed: ${k.title}.") }, label = { Text(k.title) })
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("Effects", color = Palette.Brass)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (fx in Effect.entries) {
            FilterChip(selected = false, onClick = { synchronized(world) { world.trigger(fx) } }, label = { Text(fx.title) })
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("Lantern beam size", color = Palette.Brass)
    Slider(value = beamR, onValueChange = setBeamR, valueRange = 0.14f..0.45f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Show tracking readout", color = Palette.Parchment, modifier = Modifier.weight(1f))
        Switch(checked = showDebug, onCheckedChange = setDebug)
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { synchronized(world) { world.clear() }; onDone("Cleared everything.") }) { Text("Remove everything") }
        OutlinedButton(onClick = { ctl.clearSatchel(); onDone("Satchel emptied.") }) { Text("Empty satchel") }
    }
}
