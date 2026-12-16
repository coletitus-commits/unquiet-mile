package com.unquietmile.app.ui

import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unquietmile.app.audio.WhisperSynth
import com.unquietmile.app.lab.Anchor
import com.unquietmile.app.lab.Anchors
import com.unquietmile.app.lab.PresenceConfig
import com.unquietmile.app.lab.PresenceLibrary
import com.unquietmile.app.sensors.OrientationReading
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Presence and lantern: the screen sinks into darkness, whispers drift toward something hidden,
 * and a lantern's pool of light (held at the centre; aim it by moving the phone) reveals the clue.
 */
@Composable
fun PresenceLayer(anchor: Anchor?, o: OrientationReading?, elev: Float, onEvent: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val configs by produceState(emptyList<PresenceConfig>(), reload) { value = PresenceLibrary.store.all(context) }
    var pick by remember { mutableIntStateOf(-1) }
    val cfg = configs.getOrNull(pick) ?: configs.lastOrNull()
    var status by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = runCatching { "Imported " + PresenceLibrary.store.import(context, uri).let { it.name.ifBlank { it.id } } }
                .getOrElse { "Import failed: ${it.message}" }
            reload++
        }
    }
    if (cfg == null) return
    val folder = remember(cfg.id) { PresenceLibrary.store.folder(context, cfg.id) }

    val dark = remember(cfg.id) { Animatable(0f) }
    var lantern by remember(cfg.id) { mutableStateOf(false) }
    var lit by remember(cfg.id) { mutableFloatStateOf(0f) }
    var found by remember(cfg.id) { mutableStateOf(false) }
    LaunchedEffect(cfg.id) { dark.animateTo(cfg.darkness.coerceIn(0f, 1f), tween((cfg.fadeInSec * 1000).toInt())) }

    val whisper = remember(cfg.id) { WhisperSynth(cfg.whisperAudio?.let { a -> folder?.let { File(it, a) } }) }
    DisposableEffect(whisper) { whisper.start(); onDispose { whisper.stop() } }

    val t by produceState(0L) { val s = withFrameMillis { it }; while (true) { value = withFrameMillis { it } - s } }
    val sec = t / 1000f

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val pxPerDeg = h / Anchors.SCREEN_V_FOV
        val clueHeading = anchor?.let { it.headingDeg + cfg.clue.headingOffsetDeg }
        val clueElev = anchor?.let { it.elevationDeg + cfg.clue.elevationOffsetDeg }
        val cluePos = if (clueHeading != null && clueElev != null && o != null) {
            Offset(w / 2 + Anchors.angleDiff(clueHeading, o.cameraHeadingDeg) * pxPerDeg, h / 2 - (clueElev - elev) * pxPerDeg)
        } else null
        val flick = 1f + cfg.lanternFlicker * (0.06f * sin(sec * 9f) + 0.04f * sin(sec * 23f + 1f))
        val radius = w * cfg.lanternRadius * flick
        // The light sways a little, like a lantern held at arm's length.
        val light = Offset(w / 2 + sin(sec * 0.8f) * w * 0.015f, h * 0.45f + sin(sec * 1.1f) * h * 0.01f)
        val dist = cluePos?.let { hypot(it.x - light.x, it.y - light.y) } ?: Float.MAX_VALUE
        val inLight = lantern && dist < radius * 0.7f

        // Whispers lean toward the clue and swell as the light nears it.
        if (!found) {
            val dh = clueHeading?.let { c -> o?.let { Anchors.angleDiff(c, it.cameraHeadingDeg) } } ?: 0f
            whisper.pan = (dh / 50f).coerceIn(-1f, 1f)
            val closeness = (1f - (dist / (w * 1.2f))).coerceIn(0f, 1f)
            whisper.level = cfg.whisperVolume * dark.value * (0.3f + 0.7f * closeness)
        } else {
            whisper.level = 0f
        }
        LaunchedEffect(inLight, found) {
            if (!inLight || found) { lit = 0f; return@LaunchedEffect }
            val start = withFrameMillis { it }
            while (lit < cfg.clue.holdSec) { lit = (withFrameMillis { it } - start) / 1000f }
        }
        val ready = lit >= cfg.clue.holdSec

        // The clue, drawn under the darkness so only the light reveals it.
        if (cluePos != null && !found) {
            Box(
                Modifier.offset { IntOffset((cluePos.x - 36.dp.toPx()).roundToInt(), (cluePos.y - 36.dp.toPx()).roundToInt()) }.size(72.dp)
                    .background(Brush.radialGradient(listOf(Palette.Brass.copy(alpha = if (ready) 0.7f else 0.25f), Color.Transparent)), CircleShape)
                    .clickable(enabled = ready) {
                        found = true
                        scope.launch { dark.animateTo(0f, tween(2500)) }
                        cfg.foundAudio?.let { a -> folder?.let { File(it, a) } }?.takeIf { it.exists() }?.let { f ->
                            runCatching { MediaPlayer().apply { setDataSource(f.path); prepare(); setOnCompletionListener { it.release() }; start() } }
                        }
                        onEvent("Clue found; the presence withdraws.")
                    },
                contentAlignment = Alignment.Center,
            ) {
                when (cfg.clue.icon) {
                    "key" -> Icon(Icons.Filled.Key, "Clue", tint = Palette.Parchment, modifier = Modifier.size(40.dp))
                    "watch" -> Icon(Icons.Filled.Watch, "Clue", tint = Palette.Parchment, modifier = Modifier.size(40.dp))
                    "page" -> Icon(Icons.Filled.Description, "Clue", tint = Palette.Parchment, modifier = Modifier.size(40.dp))
                    "vial" -> Icon(Icons.Filled.Science, "Clue", tint = Palette.Parchment, modifier = Modifier.size(40.dp))
                    else -> LabEnvelope(Modifier.size(64.dp, 44.dp), 1f)
                }
            }
        }

        // Darkness with the lantern's pool of light cut into it.
        Canvas(Modifier.fillMaxSize()) {
            val a = dark.value
            if (a <= 0f) return@Canvas
            if (lantern) {
                drawRect(
                    Brush.radialGradient(
                        0f to Color(0x22FFB347), 0.55f to Color.Black.copy(alpha = a * 0.15f), 1f to Color.Black.copy(alpha = a),
                        center = light, radius = radius,
                    )
                )
            } else {
                drawRect(Color.Black.copy(alpha = a))
                // The faintest hint of something drifting.
                val drift = Offset(w / 2 + sin(sec * 0.3f) * w * 0.3f, h * 0.4f + sin(sec * 0.21f) * h * 0.1f)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFBFC8CC).copy(alpha = 0.05f * a), Color.Transparent), drift, w * 0.35f), w * 0.35f, drift)
            }
        }

        if (lantern && !found) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp).size(70.dp, 120.dp)) { Lantern(flick) }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp, start = 12.dp, end = 12.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (found) {
                Text(
                    if (cfg.placeholder) cfg.foundText else "Found.",
                    color = Palette.Parchment, fontSize = 15.sp,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(10.dp),
                )
                OutlinedButton(onClick = {
                    found = false; lantern = false
                    scope.launch { dark.animateTo(cfg.darkness, tween((cfg.fadeInSec * 1000).toInt())) }
                }) { Text("Again", color = Color.White) }
            } else {
                if (anchor == null) Text("Point the camera at the spot and tap \"Pin here\" at the top.", color = Color.White, fontSize = 13.sp)
                else if (ready) Text("There. Tap it.", color = Palette.Brass, fontSize = 15.sp)
                else if (lantern && cluePos != null && abs(cluePos.x - light.x) > w) Text("The whispers are louder to the ${if (cluePos.x > light.x) "right" else "left"}…", color = Palette.ParchmentDim, fontSize = 13.sp)
                Button(onClick = { lantern = !lantern }) { Text(if (lantern) "Lower lantern" else "Raise lantern") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (configs.size > 1) configs.forEachIndexed { i, c -> FilterChip(selected = c.id == cfg.id, onClick = { pick = i }, label = { Text(c.name.ifBlank { c.id }) }) }
                OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "text/plain")) }) { Text("Import…", color = Color.White) }
            }
            status?.let { Text(it, color = Palette.Brass, fontSize = 12.sp) }
        }
    }
}
