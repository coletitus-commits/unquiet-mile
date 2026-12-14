package com.unquietmile.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.data.FeatureLabels
import com.unquietmile.app.data.FeatureMarker
import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.media.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.roundToInt

private data class MarkerEdit(val marker: FeatureMarker, val isNew: Boolean)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhotoScreen(photoId: String, onBack: () -> Unit) {
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val photo by repo.photo(photoId).collectAsStateWithLifecycle(initialValue = null)
    val p = photo

    val bitmap by produceState<Bitmap?>(null, p?.fileName) {
        val name = p?.fileName ?: return@produceState
        value = withContext(Dispatchers.IO) { ImageUtils.loadUpright(repo.mediaFile(name), 2048) }
    }
    val markers = remember(p?.markersJson) { SurveyRepository.decodeMarkers(p?.markersJson ?: "[]") }
    var caption by remember(p?.id) { mutableStateOf(p?.caption ?: "") }
    var editing by remember { mutableStateOf<MarkerEdit?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(caption) {
        delay(600)
        val cur = photo ?: return@LaunchedEffect
        if (cur.caption != caption) repo.updatePhoto(cur.copy(caption = caption))
    }

    fun saveMarkers(list: List<FeatureMarker>) {
        val cur = photo ?: return
        scope.launch { repo.updatePhoto(cur.copy(markersJson = SurveyRepository.encodeMarkers(list))) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (p?.kind == PhotoKinds.VICTORIAN) "Victorian artwork" else "Photo") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete photo") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())) {
            val bmp = bitmap
            Box(Modifier.fillMaxWidth().background(Color.Black)) {
                if (bmp != null) {
                    MarkableImage(bmp, markers,
                        onTapEmpty = { x, y -> editing = MarkerEdit(FeatureMarker(UUID.randomUUID().toString(), x, y, ""), true) },
                        onTapMarker = { editing = MarkerEdit(it, false) },
                    )
                } else {
                    Text("Loading…", color = Color.White, modifier = Modifier.padding(48.dp).align(Alignment.Center))
                }
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Tap the picture to mark a feature (a window, doorway, rooftop, bench…) where something could appear later.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (markers.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        markers.forEachIndexed { i, m ->
                            AssistChip(onClick = { editing = MarkerEdit(m, false) }, label = { Text("${i + 1}. ${m.label}") })
                        }
                    }
                }
                OutlinedTextField(
                    value = caption, onValueChange = { caption = it },
                    label = { Text("Caption") }, modifier = Modifier.fillMaxWidth(), minLines = 2,
                )
                if (p != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = p.kind == PhotoKinds.REFERENCE, onClick = {
                            scope.launch { repo.updatePhoto(p.copy(kind = PhotoKinds.REFERENCE)) }
                        }, label = { Text("Real photo") })
                        FilterChip(selected = p.kind == PhotoKinds.VICTORIAN, onClick = {
                            scope.launch { repo.updatePhoto(p.copy(kind = PhotoKinds.VICTORIAN)) }
                        }, label = { Text("Victorian artwork") })
                    }
                    Text(
                        listOfNotNull(
                            "Taken ${Fmt.date(p.takenAt)}",
                            p.latitude?.let { "at ${Fmt.coord(p.latitude)}, ${Fmt.coord(p.longitude)} (${Fmt.accuracy(p.accuracyM)})" },
                            p.headingDeg?.let { "facing ${Fmt.heading(it)}" },
                            p.elevationDeg?.let { "tilt ${it.roundToInt()}°" },
                        ).joinToString(", "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    editing?.let { edit ->
        MarkerDialog(
            edit = edit,
            onDismiss = { editing = null },
            onSave = { m ->
                editing = null
                saveMarkers(if (edit.isNew) markers + m else markers.map { if (it.id == m.id) m else it })
            },
            onDelete = {
                editing = null
                saveMarkers(markers.filterNot { it.id == edit.marker.id })
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this photo?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    photo?.let { ph -> repo.appScope.launch { repo.deletePhoto(ph) } }
                    onBack()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MarkableImage(
    bitmap: Bitmap,
    markers: List<FeatureMarker>,
    onTapEmpty: (Float, Float) -> Unit,
    onTapMarker: (FeatureMarker) -> Unit,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val hitRadius = with(density) { 28.dp.toPx() }
    val currentMarkers by rememberUpdatedState(markers)
    val aspect = bitmap.width.toFloat() / bitmap.height

    // The image fills the width, so the displayed rect is the whole box (aspect ratio is kept).
    Box(
        Modifier.fillMaxWidth()
            .then(Modifier.aspectRatioSafe(aspect))
            .onSizeChanged { size = it }
            .pointerInput(bitmap) {
                detectTapGestures { pos ->
                    if (size.width == 0) return@detectTapGestures
                    val hit = currentMarkers.minByOrNull { hypot(it.x * size.width - pos.x, it.y * size.height - pos.y) }
                    if (hit != null && hypot(hit.x * size.width - pos.x, hit.y * size.height - pos.y) < hitRadius) {
                        onTapMarker(hit)
                    } else {
                        onTapEmpty((pos.x / size.width).coerceIn(0f, 1f), (pos.y / size.height).coerceIn(0f, 1f))
                    }
                }
            }
    ) {
        Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val r = 14.dp.toPx()
            markers.forEach { m ->
                val c = Offset(m.x * this.size.width, m.y * this.size.height)
                drawCircle(Color.Black.copy(alpha = 0.5f), r + 3, c)
                drawCircle(Palette.Brass, r, c, style = Stroke(width = 4.dp.toPx()))
                drawCircle(Palette.Brass, 3.dp.toPx(), c)
            }
        }
        markers.forEachIndexed { i, m ->
            val x = with(density) { (m.x * size.width).toDp() }
            val y = with(density) { (m.y * size.height).toDp() }
            Text(
                "${i + 1}. ${m.label}", color = Color.White, fontSize = 12.sp,
                modifier = Modifier.padding(start = x + 16.dp, top = (y - 8.dp).coerceAtLeast(0.dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp),
            )
        }
    }
}

/** aspectRatio() that tolerates odd values. */
private fun Modifier.aspectRatioSafe(ratio: Float): Modifier =
    if (ratio.isFinite() && ratio > 0f) this.aspectRatio(ratio) else this

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkerDialog(edit: MarkerEdit, onDismiss: () -> Unit, onSave: (FeatureMarker) -> Unit, onDelete: () -> Unit) {
    var label by remember { mutableStateOf(edit.marker.label) }
    var note by remember { mutableStateOf(edit.marker.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (edit.isNew) "Mark a feature" else "Edit marker") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FeatureLabels.suggestions.forEach { s ->
                        FilterChip(selected = label == s, onClick = { label = s }, label = { Text(s) })
                    }
                }
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("What is it?") }, singleLine = true)
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note (optional)") })
            }
        },
        confirmButton = {
            TextButton(enabled = label.isNotBlank(), onClick = { onSave(edit.marker.copy(label = label.trim(), note = note.trim())) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!edit.isNew) TextButton(onClick = onDelete) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
