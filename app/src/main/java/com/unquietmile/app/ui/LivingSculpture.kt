package com.unquietmile.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.data.SurveyPhoto
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.lab.Anchors
import com.unquietmile.app.lab.FigureLayout
import com.unquietmile.app.lab.SculptureLayout
import com.unquietmile.app.lab.SculptureLibrary
import com.unquietmile.app.lab.SculpturePackage
import com.unquietmile.app.lab.SculptureVoices
import com.unquietmile.app.lens.LensLooks
import com.unquietmile.app.lens.LensOverlays
import com.unquietmile.app.lens.LensSettings
import com.unquietmile.app.media.ImageUtils
import com.unquietmile.app.sensors.OrientationReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Live state of one figure, driven by the bickering director and drawn by the puppet renderer. */
private class FigureState {
    var speaking by mutableStateOf(false)
    /** null = idle, "player", or another figure's id. */
    var lookAt by mutableStateOf<String?>(null)
}

/**
 * The living sculpture: the place's photo, cut into one puppet per "Head" marker, animated over the
 * camera with the Lens look, while the figures talk among themselves.
 */
@Composable
fun LivingSculptureLayer(
    loc: SurveyLocation?, photos: List<SurveyPhoto>, o: OrientationReading?, elev: Float, here: android.location.Location?,
    lens: LensSettings, onEvent: (String) -> Unit,
) {
    val context = LocalContext.current
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val packages by produceState(emptyList<SculpturePackage>(), reload) { value = SculptureLibrary.all(context) }
    var pkgIndex by remember { mutableIntStateOf(-1) }
    // Default: the package whose geofence is nearest this place.
    val pkg = packages.getOrNull(pkgIndex) ?: packages.minByOrNull { p ->
        val g = p.geofence; val la = loc?.latitude; val lo = loc?.longitude
        if (g == null || la == null || lo == null) Float.MAX_VALUE
        else FloatArray(1).also { android.location.Location.distanceBetween(la, lo, g.latitude, g.longitude, it) }[0]
    }
    var status by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = runCatching { "Imported " + SculptureLibrary.import(context, uri) }.getOrElse { "Import failed: ${it.message}" }
            reload++
        }
    }

    // Puppet source: a photo with "Head" markers. Victorian artwork wins if it has them.
    val withHeads = photos.filter { p -> SurveyRepository.decodeMarkers(p.markersJson).any { it.label.trim().equals("head", true) } }
    val source = withHeads.firstOrNull { it.kind == PhotoKinds.VICTORIAN } ?: withHeads.firstOrNull()
    val reference = photos.firstOrNull { it.kind == PhotoKinds.REFERENCE && it.headingDeg != null }
    val bitmap by produceState<ImageBitmap?>(null, source?.id) {
        value = source?.let { s -> withContext(Dispatchers.IO) { ImageUtils.loadUpright(repo.mediaFile(s.fileName), 1600)?.asImageBitmap() } }
    }
    val layout = remember(source?.markersJson, bitmap, pkg) {
        val b = bitmap
        if (source == null || b == null || pkg == null) null
        else SculptureLayout.fromMarkers(SurveyRepository.decodeMarkers(source.markersJson), pkg.figures.size, b.height.toFloat() / b.width)
    }

    var awake by remember { mutableStateOf(false) }
    val wake = remember { Animatable(0f) }
    var heading0 by remember { mutableFloatStateOf(0f) }
    var elev0 by remember { mutableFloatStateOf(0f) }
    val states = remember(pkg?.id) { mutableStateMapOf<String, FigureState>().apply { pkg?.figures?.forEach { put(it.id, FigureState()) } } }
    var caption by remember { mutableStateOf<String?>(null) }
    val voices = remember { SculptureVoices(context) }
    DisposableEffect(Unit) { onDispose { voices.shutdown() } }

    val distanceM = remember(here, pkg) {
        val g = pkg?.geofence; val h = here
        if (g == null || h == null) null else FloatArray(1).also { android.location.Location.distanceBetween(h.latitude, h.longitude, g.latitude, g.longitude, it) }[0]
    }
    val inside = distanceM != null && pkg?.geofence != null && distanceM <= pkg.geofence.radiusM
    val advice = reference?.let { AlignmentAdvice.lines(it, o, here) }.orEmpty()
    val aligned = advice.isNotEmpty() && advice.all { it.ok }

    fun wakeUp() {
        if (awake || layout == null) return
        o?.let { heading0 = it.cameraHeadingDeg }; elev0 = elev
        awake = true
        scope.launch { wake.animateTo(1f, tween(2500)) }
        onEvent("The sculpture woke.")
    }
    fun sleep() {
        awake = false; voices.stop(); caption = null
        states.values.forEach { it.speaking = false; it.lookAt = null }
        scope.launch { wake.animateTo(0f, tween(1200)) }
    }
    // Wakes by itself when you're inside the geofence and lined up for two seconds.
    LaunchedEffect(inside && aligned) { if (inside && aligned) { delay(2000); wakeUp() } }

    // The director: lines in order, pauses between, idle glances at the player.
    LaunchedEffect(awake, pkg?.id) {
        val p = pkg ?: return@LaunchedEffect
        if (!awake || p.lines.isEmpty()) return@LaunchedEffect
        delay(2600)
        val folder = SculptureLibrary.folder(context, p.id)
        while (isActive) {
            for (line in p.lines) {
                val fig = p.figures.firstOrNull { it.id == line.speaker } ?: continue
                val st = states[fig.id] ?: continue
                // Listeners turn toward the speaker; the speaker looks where the line says.
                states.forEach { (id, s) -> if (id != fig.id) s.lookAt = if (Random.nextFloat() < 0.7f) fig.id else null }
                st.lookAt = line.lookAt
                st.speaking = true
                caption = if (p.placeholder) "${fig.name}: ${line.text}" else "${fig.name} is speaking"
                val idx = p.figures.indexOf(fig)
                val pan = fig.voice.pan + (o?.let { Anchors.angleDiff(heading0, it.cameraHeadingDeg) / 45f } ?: 0f) + (idx - (p.figures.size - 1) / 2f) * 0.05f
                voices.say(line.text, line.audio?.let { a -> folder?.let { File(it, a) } }, fig.voice, pan)
                st.speaking = false
                caption = null
                val pause = p.pauseSec.min + Random.nextFloat() * (p.pauseSec.max - p.pauseSec.min)
                // Now and then someone glances at the player, then pointedly looks away.
                p.figures.forEach { f -> if (Random.nextFloat() < f.glanceAtPlayer) states[f.id]?.lookAt = "player" }
                delay((pause * 1000).toLong())
                states.values.forEach { if (it.lookAt == "player") it.lookAt = null }
            }
            delay((p.loopPauseSec * 1000).toLong())
        }
    }

    val t by produceState(0L) { val s = withFrameMillis { it }; while (true) { value = withFrameMillis { it } - s } }

    Box(Modifier.fillMaxSize()) {
        val img = bitmap
        if (!awake && source != null) {
            AsyncImage(repo.mediaFile(source.fileName), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.3f))
        }
        if (img != null && layout != null && pkg != null && wake.value > 0f) {
            val matrix = remember(lens) { ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(LensLooks.matrix(lens).array)) }
            Canvas(Modifier.fillMaxSize().alpha(wake.value)) {
                val pxPerDeg = size.height / Anchors.SCREEN_V_FOV
                val drift = o?.let { Offset(-Anchors.angleDiff(it.cameraHeadingDeg, heading0) * pxPerDeg, (elev - elev0) * pxPerDeg) } ?: Offset.Zero
                drawPuppets(img, layout, pkg, states, t / 1000f, drift, matrix)
            }
            LensOverlays(lens.copy(fog = maxOf(lens.fog, 0.25f * (1 - wake.value) + 0.1f)))
        }

        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp, start = 12.dp, end = 12.dp).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            caption?.let { Text(it, color = Palette.Parchment, fontSize = 15.sp) }
            when {
                pkg == null -> Text("No sculpture files found.", color = Color.White)
                loc == null -> Text("Choose the sculpture's place in the AR Laboratory first.", color = Color.White)
                source == null -> Text(
                    "Open this place's photo and tap each face, labelling it \"Head\" (top to bottom). Then come back.",
                    color = Color.White,
                )
                !awake -> {
                    distanceM?.let { d ->
                        Text(if (inside) "You're at the sculpture." else "Sculpture is ${Fmt.distance(d)} away.", color = if (inside) Palette.Verdigris else Color.White, fontSize = 13.sp)
                    }
                    advice.forEach { l -> Text((if (l.ok) "✓ " else "• ") + l.text, color = if (l.ok) Palette.Verdigris else Color.White, fontSize = 13.sp) }
                    if (layout != null && layout.size < pkg.figures.size) {
                        Text("Found ${layout.size} \"Head\" markers for ${pkg.figures.size} figures; the rest stay still.", color = Palette.Amber, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { wakeUp() }) { Text("Wake it") }
                        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "text/plain")) }) { Text("Import…") }
                    }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton(onClick = { sleep() }) { Text("Let it sleep") } }
            }
            if (packages.size > 1 && !awake) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    packages.forEachIndexed { i, p -> FilterChip(selected = p.id == pkg?.id, onClick = { pkgIndex = i }, label = { Text(p.name.ifBlank { p.id }) }) }
                }
            }
            status?.let { Text(it, color = Palette.Brass, fontSize = 12.sp) }
        }
    }
}

private fun parseColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFFFF6A2A))

private fun DrawScope.drawPuppets(
    img: ImageBitmap, layout: List<FigureLayout>, pkg: SculpturePackage, states: Map<String, FigureState>,
    sec: Float, drift: Offset, filter: ColorFilter,
) {
    val iw = img.width.toFloat(); val ih = img.height.toFloat()
    val s = maxOf(size.width / iw, size.height / ih)
    val ox = (size.width - iw * s) / 2 + drift.x
    val oy = (size.height - ih * s) / 2 + drift.y
    fun scr(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
    fun part(src: Rect, dst: Rect) = drawImage(
        img, srcOffset = IntOffset(src.left.roundToInt(), src.top.roundToInt()),
        srcSize = IntSize(src.width.roundToInt().coerceAtLeast(1), src.height.roundToInt().coerceAtLeast(1)),
        dstOffset = IntOffset(dst.left.roundToInt(), dst.top.roundToInt()),
        dstSize = IntSize(dst.width.roundToInt().coerceAtLeast(1), dst.height.roundToInt().coerceAtLeast(1)),
        colorFilter = filter,
    )
    fun clampRect(r: Rect) = Rect(r.left.coerceIn(0f, iw), r.top.coerceIn(0f, ih), r.right.coerceIn(0f, iw), r.bottom.coerceIn(0f, ih))
    fun toScreen(r: Rect) = Rect(scr(r.left, r.top), scr(r.right, r.bottom))

    // The still photo underneath.
    part(Rect(0f, 0f, iw, ih), Rect(ox, oy, ox + iw * s, oy + ih * s))

    // Bottom figure first, so the ones above are drawn over it.
    for (i in layout.indices.reversed()) {
        val fig = pkg.figures.getOrNull(i) ?: continue
        val st = states[fig.id] ?: continue
        val l = layout[i]
        val r = l.headR * ih
        val hx = l.headX * iw; val hy = l.headY * ih
        val band = clampRect(Rect(hx - r * 1.3f, l.bandTop * ih, hx + r * 1.3f, l.bandBottom * ih))
        val pivot = scr(hx, band.bottom)
        val sway = sin(sec * (0.6f + i * 0.17f) + i * 1.7f) * fig.swayDeg
        val lookIdx = st.lookAt?.let { id -> pkg.figures.indexOfFirst { it.id == id } } ?: -1
        val (turn, tilt) = when {
            st.lookAt == "player" -> 0f to 0f
            lookIdx >= 0 -> (if (lookIdx < i) -0.6f else 0.6f) * fig.headTurn to (if (lookIdx < i) -5f else 5f)
            else -> sin(sec * 0.35f + i * 2.1f) * fig.headTurn to 0f
        }
        val mouth = if (st.speaking) (0.35f + 0.65f * abs(sin(sec * 13f + i)) * (0.6f + 0.4f * sin(sec * 3.1f))) else 0f
        withTransform({ rotate(sway, pivot) }) {
            // Body band, redrawn so it moves with the sway (rounded so the edges blend).
            val bandScreen = toScreen(band)
            clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(bandScreen, androidx.compose.ui.geometry.CornerRadius(r * s * 0.8f))) }) {
                part(band, bandScreen)
            }
            // Head: a round cut-out, shifted sideways for a turn and tilted toward whoever it watches.
            val head = clampRect(Rect(hx - r, hy - r, hx + r, hy + r))
            val hc = scr(hx, hy)
            val shift = turn * r * s
            withTransform({ rotate(tilt, hc) }) {
                val circle = Path().apply { addOval(Rect(hc.x - r * s * 0.88f + shift, hc.y - r * s * 1.03f, hc.x + r * s * 0.88f + shift, hc.y + r * s * 1.03f)) }
                clipPath(circle) {
                    val dst = toScreen(head).let { Rect(it.left + shift, it.top, it.right + shift, it.bottom) }
                    part(head, dst)
                    // Jaw: the lower part of the face drops, showing darkness behind.
                    if (mouth > 0f) {
                        val jawTop = hy + r * fig.jawLine
                        val drop = mouth * r * 0.22f * s
                        val gapTop = scr(hx, jawTop).y
                        drawRect(Color(0xFF070505), Offset(hc.x - r * s * 0.6f + shift, gapTop), Size(r * s * 1.2f, drop + 2f))
                        val jaw = clampRect(Rect(hx - r, jawTop, hx + r, hy + r))
                        val jd = toScreen(jaw)
                        part(jaw, Rect(jd.left + shift, jd.top + drop, jd.right + shift, jd.bottom + drop))
                    }
                }
                // Eyes: a flickering glow, brighter when it looks at you.
                val color = parseColor(fig.eyeColor)
                val bright = if (st.lookAt == "player") 1f else 0.55f
                val flick = (0.7f + 0.3f * sin(sec * 11f + i * 3f)) * bright
                fig.eyes.forEach { e ->
                    if (e.size < 2) return@forEach
                    val c = Offset(hc.x + shift + e[0] * r * s + turn * r * s * 0.3f, hc.y + e[1] * r * s)
                    val rad = r * s * 0.2f
                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = flick), color.copy(alpha = 0f)), c, rad * 1.8f), rad * 1.8f, c)
                    drawCircle(Color.White.copy(alpha = 0.8f * flick), rad * 0.25f, c)
                }
            }
        }
    }
}
