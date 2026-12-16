package com.unquietmile.app.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.View
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.lens.LensCameraLayer
import com.unquietmile.app.lens.rememberCameraPreview
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.sensors.OrientationReading
import com.unquietmile.app.sensors.OrientationTracker
import com.unquietmile.app.story.d
import com.unquietmile.app.story.o
import com.unquietmile.app.story.s
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

private fun angleDiff(a: Float, b: Float): Float = ((a - b + 540f) % 360f) - 180f

@Composable
fun LensScreen(encounterId: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cm = rememberCases()
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val e = rememberEngine()
    val en = encounterId?.let { e?.case?.encountersById?.get(it) }
    val pres = en?.o("presentation")
    val kind = pres?.s("type")

    val lensStore = rememberLensStore()
    val lensSettings by lensStore.current.collectAsStateWithLifecycle()
    val lensName by lensStore.currentName.collectAsStateWithLifecycle()
    var orientation by remember { mutableStateOf<OrientationReading?>(null) }
    var found by remember { mutableStateOf(encounterId != null && e?.state?.encounters?.contains(encounterId) == true) }
    var revealedLine by remember { mutableStateOf<String?>(null) }
    val here by rememberCurrentLocation()
    val moving = (here?.takeIf { it.hasSpeed() }?.speed ?: 0f) > 1.3f

    // Where to aim: a feature marked on a survey photo, else the direction the place was photographed.
    val target by produceState<Pair<Float, Float>?>(null, encounterId) {
        val place = en?.s("place") ?: return@produceState
        val markerRef = pres?.s("markerRef")
        if (markerRef != null) {
            val photos = repo.allPhotos.first()
            for (p in photos) {
                val m = SurveyRepository.decodeMarkers(p.markersJson).firstOrNull { it.id == markerRef } ?: continue
                val h = p.headingDeg ?: continue
                value = OrientationTracker.normalize(h + (m.x - 0.5f) * 65f) to ((p.elevationDeg ?: 0f) - (m.y - 0.5f) * 50f)
                return@produceState
            }
        }
        val loc = cm.placeLocations()[place]
        val placement = pres?.s("placement")
        val elev = when (placement) { "rooftop" -> 18f; "ground" -> -18f; else -> 0f }
        value = loc?.headingDeg?.let { it to elev }
    }

    val tracker = remember { OrientationTracker(context) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { tracker.readings().collect { orientation = it } }
    }

    val previewView = rememberCameraPreview()

    fun complete() {
        val id = encounterId ?: return
        if (found) return
        found = true
        scope.launch {
            cm.act { it.completeEncounter(id, remote = false) }
            revealedLine = pres?.s("line")
        }
    }

    // Apparitions finish by being witnessed for their duration.
    var apparitionAlpha by remember { mutableFloatStateOf(0f) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LensCameraLayer(previewView, lensSettings)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val o = orientation
            val t = target
            val pxPerDeg = with(density) { maxWidth.toPx() } / 60f
            val (dx, dy) = if (t != null && o != null) {
                angleDiff(t.first, o.cameraHeadingDeg) * pxPerDeg to -(t.second - o.cameraElevationDeg) * pxPerDeg
            } else 0f to 0f
            val inView = t == null || (abs(dx) < with(density) { maxWidth.toPx() } * 0.6f)
            if (en != null && !found && !moving && inView && kind in setOf("arObject", "apparition", null)) {
                val cx = with(density) { (maxWidth / 2).toPx() } + dx
                val cy = with(density) { (maxHeight / 2).toPx() } + dy
                if (kind == "apparition") {
                    val duration = (pres?.d("durationSec") ?: 6.0).toLong() * 1000
                    LaunchedEffect(encounterId) {
                        for (i in 0..20) { apparitionAlpha = i / 20f * 0.75f; delay(60) }
                        delay(duration)
                        for (i in 20 downTo 0) { apparitionAlpha = i / 20f * 0.75f; delay(60) }
                        complete()
                    }
                    Canvas(Modifier.size(120.dp, 260.dp).offset { androidx.compose.ui.unit.IntOffset((cx - 60.dp.toPx()).toInt(), (cy - 130.dp.toPx()).toInt()) }.alpha(apparitionAlpha)) {
                        val w = size.width; val h = size.height
                        drawOval(Color(0xCC0E0C0A), Offset(w * 0.35f, 0f), Size(w * 0.3f, h * 0.16f))
                        val body = Path().apply {
                            moveTo(w * 0.5f, h * 0.14f); lineTo(w * 0.85f, h * 0.95f); lineTo(w * 0.15f, h * 0.95f); close()
                        }
                        drawPath(body, Brush.verticalGradient(listOf(Color(0xCC0E0C0A), Color(0x000E0C0A))))
                    }
                } else {
                    val evidenceImage = en.let { x ->
                        x["onComplete"]?.toString()?.let { Regex("\"giveEvidence\":\"(ev\\.[0-9]+)\"").find(it)?.groupValues?.get(1) }
                    }?.let { evId -> e?.case?.evidence?.get(evId)?.let { ev -> e?.asset(ev["image"]) } }?.let { e?.let { eng -> cm.assetFile(eng, it) } }
                    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0.85f, 1.1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "s")
                    Box(
                        Modifier.offset { androidx.compose.ui.unit.IntOffset((cx - 50.dp.toPx()).toInt(), (cy - 35.dp.toPx()).toInt()) }
                            .size(100.dp, 70.dp)
                            .clickable { complete() },
                    ) {
                        if (evidenceImage != null) {
                            AsyncImage(model = evidenceImage, contentDescription = "Something", modifier = Modifier.fillMaxSize().alpha(0.95f))
                        } else {
                            Envelope(Modifier.fillMaxSize(), pulse)
                        }
                    }
                }
            }
            // Bearing hint
            if (en != null && !found) {
                val hint = when {
                    moving -> "Stand still to use the Lens."
                    t == null -> "Look around slowly."
                    o == null -> ""
                    abs(angleDiff(t.first, o.cameraHeadingDeg)) > 20 -> if (angleDiff(t.first, o.cameraHeadingDeg) > 0) "Turn right…" else "Turn left…"
                    else -> if (kind == "apparition") "Hold still. Watch." else "There. Tap it."
                }
                Text(hint, color = Color.White, fontSize = 16.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 90.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
                Text("The Lens", color = Palette.Brass, fontSize = 20.sp, modifier = Modifier.weight(1f))
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            revealedLine?.let { lid ->
                if (e != null) Box(Modifier.fillMaxWidth().padding(12.dp).background(Color(0xE61F1914), RoundedCornerShape(12.dp)).padding(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpokenLine(e, lid)
                        Button(onClick = onBack) { Text("Into the notebook") }
                    }
                }
            }
            if (found && revealedLine == null && en != null) {
                Box(Modifier.fillMaxWidth().padding(12.dp).background(Color(0xE61F1914), RoundedCornerShape(12.dp)).padding(12.dp)) {
                    Button(onClick = onBack) { Text("Recorded. Return") }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                lensStore.all().forEach { p ->
                    FilterChip(
                        selected = lensName == p.name, onClick = { lensStore.setCurrent(p.settings, p.name) }, label = { Text(p.name) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.4f), labelColor = Color.White),
                    )
                }
            }
        }
    }
}

@Composable
private fun Envelope(modifier: Modifier, scale: Float) {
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
