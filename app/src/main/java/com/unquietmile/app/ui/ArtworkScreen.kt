package com.unquietmile.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.FeatureMarker
import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.lens.LensOverlays
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Places that have (or could have) Victorian artwork. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtworkListScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val repo = rememberRepository()
    val locations by repo.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    val photos by repo.allPhotos.collectAsStateWithLifecycle(initialValue = emptyList())
    Scaffold(topBar = {
        TopAppBar(title = { Text("Victorian artwork") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(
                    "To add artwork: open a place in Survey and tap \"Victorian artwork\" to pick the transformed image from your gallery. " +
                        "Add several for different states (day, night, haunted…) and caption each one with its state name.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val withArt = locations.filter { l -> photos.any { it.locationId == l.id && it.kind == PhotoKinds.VICTORIAN } }
            if (withArt.isEmpty()) item { Text("No places have artwork yet.", modifier = Modifier.padding(vertical = 24.dp)) }
            items(withArt, key = { it.id }) { l ->
                val mine = photos.filter { it.locationId == l.id }
                val art = mine.filter { it.kind == PhotoKinds.VICTORIAN }
                Card(Modifier.fillMaxWidth().clickable { onOpen(l.id) }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(repo.mediaFile(art.first().fileName), null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp)))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(l.realName, fontWeight = FontWeight.Bold)
                            Text("${art.size} Victorian · ${mine.size - art.size} reference", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

private enum class ViewMode(val label: String) { WIPE("Before/after"), FADE("Crossfade") }

/** Before/after, crossfade, hotspots, overlays and linked audio for one place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtworkViewerScreen(locationId: String, onBack: () -> Unit, onAlign: (photoId: String) -> Unit, onLive: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as UnquietApp
    val repo = rememberRepository()
    val lab = rememberLabDao()
    val scope = rememberCoroutineScope()
    val loc by remember(locationId) { repo.location(locationId) }.collectAsStateWithLifecycle(initialValue = null)
    val photos by remember(locationId) { repo.photos(locationId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cues by remember(locationId) { lab.observeCuesFor(locationId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val nowPlaying by app.audio.now.collectAsStateWithLifecycle()
    val refs = photos.filter { it.kind == PhotoKinds.REFERENCE }
    val states = photos.filter { it.kind == PhotoKinds.VICTORIAN }
    var refIndex by remember { mutableIntStateOf(0) }
    var stateIndex by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(ViewMode.WIPE) }
    var split by remember { mutableFloatStateOf(0.5f) }
    val fade = remember { Animatable(0f) }
    var hotspots by remember { mutableStateOf(true) }
    var atmosphere by remember { mutableStateOf(false) }
    var openMarker by remember { mutableStateOf<FeatureMarker?>(null) }

    Scaffold(topBar = {
        TopAppBar(title = { Text(loc?.realName ?: "Artwork") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val before = refs.getOrNull(refIndex)
            val after = states.getOrNull(stateIndex)
            if (before == null && after == null) {
                Text("This place has no photos yet.")
                return@Column
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ViewMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(selected = mode == m, onClick = { mode = m }, shape = SegmentedButtonDefaults.itemShape(i, ViewMode.entries.size)) { Text(m.label) }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
                val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
                before?.let { AsyncImage(repo.mediaFile(it.fileName), "Original", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                after?.let { a ->
                    val m = when (mode) {
                        ViewMode.WIPE -> Modifier.fillMaxSize().drawWithContent {
                            clipRect(left = size.width * split) { this@drawWithContent.drawContent() }
                        }
                        ViewMode.FADE -> Modifier.fillMaxSize().alpha(fade.value)
                    }
                    AsyncImage(repo.mediaFile(a.fileName), "Victorian", contentScale = ContentScale.Crop, modifier = m)
                }
                if (atmosphere) LensOverlays(com.unquietmile.app.lens.LensSettings(fog = 0.5f, grain = 0.4f, vignette = 0.6f, flicker = 0.3f))
                if (mode == ViewMode.WIPE && after != null && before != null) {
                    Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                        detectDragGestures { change, _ -> split = (change.position.x / size.width).coerceIn(0f, 1f) }
                    }) {
                        val x = size.width * split
                        drawLine(Palette.Brass, Offset(x, 0f), Offset(x, size.height), strokeWidth = 4f)
                        drawCircle(Palette.Brass, radius = 18f, center = Offset(x, size.height / 2))
                    }
                }
                if (hotspots) {
                    // Markers from whichever image is mostly on screen.
                    val shown = if (mode == ViewMode.FADE && fade.value > 0.5f || mode == ViewMode.WIPE && split < 0.5f) after ?: before else before ?: after
                    val markers = shown?.let { SurveyRepository.decodeMarkers(it.markersJson) } ?: emptyList()
                    val hPx = widthPx * 4f / 3f
                    markers.forEach { mk ->
                        Box(
                            Modifier.offset { IntOffset((mk.x * widthPx - 20.dp.toPx()).roundToInt(), (mk.y * hPx - 20.dp.toPx()).roundToInt()) }
                                .size(40.dp).clickable { openMarker = mk },
                            contentAlignment = Alignment.Center,
                        ) { Box(Modifier.size(18.dp).background(Palette.Brass.copy(alpha = 0.85f), CircleShape)) }
                    }
                }
                openMarker?.let { mk ->
                    Column(Modifier.align(Alignment.BottomCenter).padding(10.dp).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                        .clickable { openMarker = null }.padding(10.dp)) {
                        Text(mk.label, color = Palette.Brass, fontWeight = FontWeight.Bold)
                        if (mk.note.isNotBlank()) Text(mk.note, color = Color.White, fontSize = 13.sp)
                    }
                }
            }
            if (mode == ViewMode.FADE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(value = fade.value, onValueChange = { v -> scope.launch { fade.snapTo(v) } }, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { scope.launch { fade.animateTo(if (fade.value > 0.5f) 0f else 1f, tween(3000)) } }) { Text("Play") }
                }
            } else {
                Text("Drag across the picture to wipe between now and then.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (refs.size > 1) {
                Text("Original photo", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    refs.forEachIndexed { i, p -> FilterChip(selected = i == refIndex, onClick = { refIndex = i }, label = { Text(p.caption.ifBlank { "Photo ${i + 1}" }) }) }
                }
            }
            if (states.isNotEmpty()) {
                Text("Victorian state", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    states.forEachIndexed { i, p -> FilterChip(selected = i == stateIndex, onClick = { stateIndex = i }, label = { Text(p.caption.ifBlank { "State ${i + 1}" }) }) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hotspots", modifier = Modifier.weight(1f)); Switch(hotspots, { hotspots = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Animated atmosphere (fog, grain, gaslight)", modifier = Modifier.weight(1f)); Switch(atmosphere, { atmosphere = it })
            }
            Text(
                "Hotspots are the markers drawn on each photo. Tap a photo in the place's page to add them, with a note.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                before?.let { b -> OutlinedButton(onClick = { onAlign(b.id) }, modifier = Modifier.weight(1f)) { Text("Retake lined up") } }
                Button(onClick = onLive, modifier = Modifier.weight(1f)) { Text("See it live") }
            }
            Text("Linked audio", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (cues.isEmpty()) Text("None yet. In Workshop > Audio bench, import a sound and link it to this place.", style = MaterialTheme.typography.bodySmall)
            cues.forEach { c ->
                val playing = nowPlaying.voice == c.title || nowPlaying.ambient == c.title || nowPlaying.music == c.title
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (playing) app.audio.stopAll() else app.audio.play(c) }) {
                        Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, "Play")
                    }
                    Text("${c.title} (${c.kind})")
                }
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}
