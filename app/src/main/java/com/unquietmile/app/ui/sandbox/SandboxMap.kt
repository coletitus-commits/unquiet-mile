package com.unquietmile.app.ui.sandbox

import android.graphics.ColorMatrixColorFilter
import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.story.b
import com.unquietmile.app.story.s
import com.unquietmile.app.ui.Palette
import com.unquietmile.app.ui.StoryScaffold
import com.unquietmile.app.ui.rememberCurrentLocation
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.io.File

// ---------------------------------------------------------------- environmental transformations

/** Ordinary photographs turning into their darker counterparts, with every transition to compare. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SandboxTransformScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val optics = SandboxOptics.ui
    val lens by sb.lens.collectAsStateWithLifecycle()
    val pairs = remember {
        listOf("0001" to "0011", "0002" to "0012", "0003" to "0013", "0005" to "0015", "0006" to "0016", "0007" to "0017", "0008" to "0018")
    }
    val dir = remember { File(sb.cases.store.caseDir(sb.data.explorePack), "assets/img") }
    var index by remember { mutableStateOf(0) }
    var dark by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var scrub by remember { mutableFloatStateOf(0f) }
    var useLens by remember { mutableStateOf(false) }
    val anim by androidx.compose.animation.core.animateFloatAsState(
        if (dark) 1f else 0f,
        androidx.compose.animation.core.tween(if (optics.transition == "instant") 0 else optics.durationMs), label = "t",
    )
    val progress = if (manual) scrub else anim
    val (a, b) = pairs[index]
    StoryScaffold("Environmental transformations", nav.back) {
        Text("Photo-based: prepared pairs of the same view, ordinary and transformed. Your own places can do this too under Workshop › Victorian artwork.", style = MaterialTheme.typography.bodySmall, color = Palette.BrassDim)
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
            VeilStack(progress, optics.transition, Modifier.fillMaxSize(),
                ordinary = { AsyncImage(File(dir, "$a.webp"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) },
                veil = {
                    AsyncImage(
                        File(dir, "$b.webp"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        colorFilter = if (useLens) ColorFilter.colorMatrix(Optics.matrix(lens)) else null,
                    )
                },
            )
            if (optics.goggles) GogglesFrame(progress, optics.darkness)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pairs.indices.forEach { i -> FilterChip(i == index, { index = i; dark = false; scrub = 0f }, label = { Text("Scene ${i + 1}") }) }
        }
        Button(onClick = { manual = false; dark = !dark }, modifier = Modifier.fillMaxWidth()) { Text(if (dark) "Back to ordinary" else "Transform") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Optics.transitions.forEach { (id, name) -> FilterChip(optics.transition == id, { optics.transition = id }, label = { Text(name) }) }
        }
        Text("Transition time: ${optics.durationMs} ms", style = MaterialTheme.typography.bodySmall)
        Slider(optics.durationMs.toFloat(), { optics.durationMs = it.toInt() }, valueRange = 150f..3000f)
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scrub by hand", Modifier.weight(1f)); Switch(manual, { manual = it })
        }
        if (manual) Slider(scrub, { scrub = it })
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tint with the current lens (${Optics.byId[lens]?.name})", Modifier.weight(1f)); Switch(useLens, { useLens = it })
        }
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Goggles frame", Modifier.weight(1f)); Switch(optics.goggles, { optics.goggles = it })
        }
    }
}

// ---------------------------------------------------------------- antique map

@Composable
fun SandboxMapScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cv by sb.cases.version.collectAsStateWithLifecycle()
    val version by sb.version.collectAsStateWithLifecycle()
    val here by rememberCurrentLocation()
    val bound by produceState<Map<String, SurveyLocation>>(emptyMap(), cv) { value = sb.cases.placeLocations() }
    var style by remember { mutableStateOf("antique") }
    val e = remember(cv) { sb.cases.engine }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            controller.setZoom(16.0)
            controller.setCenter(GeoPoint(38.402, -122.824))
        }
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) mapView.onResume()
            if (ev == Lifecycle.Event.ON_PAUSE) mapView.onPause()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs); mapView.onDetach() }
    }
    var centered by remember { mutableStateOf(false) }

    StoryScaffold("Antique map", nav.back) {
        Text("Real: your sandbox places on your own surveyed locations, with live distances. Tiles are OpenStreetMap, aged with a filter.", style = MaterialTheme.typography.bodySmall, color = Palette.Verdigris)
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("antique" to "Antique", "ink" to "Ink", "plain" to "Plain").forEach { (id, n) -> FilterChip(style == id, { style = id }, label = { Text(n) }) }
        }
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(8.dp)),
            update = { map ->
                map.overlayManager.tilesOverlay.setColorFilter(
                    when (style) {
                        "antique" -> ColorMatrixColorFilter(floatArrayOf(
                            0.393f * 0.9f, 0.769f * 0.9f, 0.189f * 0.9f, 0f, 20f,
                            0.349f * 0.9f, 0.686f * 0.9f, 0.168f * 0.9f, 0f, 10f,
                            0.272f * 0.8f, 0.534f * 0.8f, 0.131f * 0.8f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f,
                        ))
                        "ink" -> ColorMatrixColorFilter(floatArrayOf(
                            0.5f, 0.9f, 0.2f, 0f, -110f, 0.5f, 0.9f, 0.2f, 0f, -115f, 0.5f, 0.9f, 0.2f, 0f, -125f, 0f, 0f, 0f, 1f, 0f,
                        ))
                        else -> null
                    },
                )
                map.overlays.clear()
                val eng = e ?: return@AndroidView
                bound.forEach { (pid, loc) ->
                    val lat = loc.latitude ?: return@forEach
                    val lon = loc.longitude ?: return@forEach
                    val p = GeoPoint(lat, lon)
                    val visited = (eng.state.visits[pid]?.count ?: 0) > 0
                    val tint = if (visited) android.graphics.Color.rgb(111, 165, 140) else android.graphics.Color.rgb(201, 164, 92)
                    map.overlays.add(Polygon(map).apply {
                        points = Polygon.pointsAsCircle(p, (eng.world.places[pid]?.let { it["arrivalRadiusM"]?.toString()?.toDoubleOrNull() } ?: loc.arrivalRadiusM.toDouble()))
                        fillPaint.color = android.graphics.Color.argb(50, android.graphics.Color.red(tint), android.graphics.Color.green(tint), android.graphics.Color.blue(tint))
                        outlinePaint.color = tint
                        outlinePaint.strokeWidth = 3f
                        infoWindow = null
                    })
                    map.overlays.add(Marker(map).apply {
                        position = p
                        title = eng.placeName(pid)
                        snippet = (if (visited) "Discovered" else "Not yet visited") + (here?.let { h -> " · ${distanceTo(h, lat, lon)} m away" } ?: "")
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    })
                }
                here?.let { h ->
                    if (sb.state.pending != null) {
                        map.overlays.add(Polygon(map).apply {
                            points = Polygon.pointsAsCircle(GeoPoint(h.latitude, h.longitude), 30.0)
                            fillPaint.color = android.graphics.Color.argb(70, 120, 90, 200)
                            outlinePaint.color = android.graphics.Color.rgb(160, 120, 255)
                            infoWindow = null
                        })
                    }
                    map.overlays.add(Marker(map).apply {
                        position = GeoPoint(h.latitude, h.longitude)
                        title = "You"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    })
                    if (!centered) { map.controller.setCenter(GeoPoint(h.latitude, h.longitude)); centered = true }
                }
                map.invalidate()
            },
        )
        if (version >= 0 && sb.state.pending != null) Text("A purple ring marks an anomaly waiting beside you.", style = MaterialTheme.typography.bodySmall)
        val eng = e ?: return@StoryScaffold
        Text("Places", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
        eng.world.places.values.forEach { pl ->
            val pid = pl.s("id") ?: return@forEach
            val loc = bound[pid]
            val visits = eng.state.visits[pid]?.count ?: 0
            val dist = loc?.let { l -> here?.let { h -> l.latitude?.let { lat -> distanceTo(h, lat, l.longitude ?: 0.0) } } }
            Column {
                Text(pl.s("name") ?: pid)
                Text(
                    when {
                        pl.b("private") -> "Private: never on maps or exports"
                        loc == null -> "Not on your map yet"
                        else -> "On ${loc.realName}" + (dist?.let { " · $it m away" } ?: "")
                    } + " · visited $visits×" + if (pl.b("daylightOnly")) " · daylight only" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TextButton(onClick = { nav.go("sb/places") }) { Text("Assign places to your locations") }
    }
}

private fun distanceTo(h: Location, lat: Double, lon: Double): Int {
    val out = FloatArray(1)
    Location.distanceBetween(h.latitude, h.longitude, lat, lon, out)
    return Math.round(out[0])
}
