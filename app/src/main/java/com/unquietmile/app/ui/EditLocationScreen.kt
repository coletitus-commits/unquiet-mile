package com.unquietmile.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.data.Categories
import com.unquietmile.app.data.PhotoKinds
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.data.VoiceNote
import com.unquietmile.app.media.VoicePlayer
import com.unquietmile.app.media.VoiceRecorder
import com.unquietmile.app.sensors.LocationTracker
import com.unquietmile.app.sensors.PositionAverager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditLocationScreen(
    locationId: String,
    onBack: () -> Unit,
    onAddPhotos: () -> Unit,
    onOpenPhoto: (String) -> Unit,
    onArtwork: () -> Unit = {},
    onArLab: () -> Unit = {},
    onAlign: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val stored by repo.location(locationId).collectAsStateWithLifecycle(initialValue = null)
    val photos by repo.photos(locationId).collectAsStateWithLifecycle(initialValue = emptyList())
    val labDao = rememberLabDao()
    val arTests by remember(locationId) { labDao.observeArTestsFor(locationId) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val notes by repo.voiceNotes(locationId).collectAsStateWithLifecycle(initialValue = emptyList())

    var draft by remember { mutableStateOf<SurveyLocation?>(null) }
    LaunchedEffect(stored) {
        val s = stored ?: return@LaunchedEffect
        val d = draft
        // First load, or a change made elsewhere (new photo, revisit): take the stored copy's
        // bookkeeping fields but keep anything the user is typing.
        draft = if (d == null) s else d.copy(updatedAt = s.updatedAt, visitCount = s.visitCount, lastVisitedAt = s.lastVisitedAt)
    }

    // Autosave shortly after typing stops, and once more when leaving the screen.
    fun differs(a: SurveyLocation?, b: SurveyLocation?) = a != null && b != null && a.copy(updatedAt = 0) != b.copy(updatedAt = 0)
    LaunchedEffect(draft) {
        delay(700)
        val d = draft
        if (differs(d, stored)) repo.updateLocation(d!!)
    }
    val latestDraft by rememberUpdatedState(draft)
    val latestStored by rememberUpdatedState(stored)
    DisposableEffect(Unit) {
        onDispose {
            val d = latestDraft
            if (differs(d, latestStored)) repo.appScope.launch { repo.updateLocation(d!!) }
        }
    }

    var confirmDelete by remember { mutableStateOf(false) }
    var measuring by remember { mutableStateOf(false) }
    var measureStatus by remember { mutableStateOf("") }

    val pickReference = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        scope.launch { uris.forEach { repo.importImage(locationId, it, PhotoKinds.REFERENCE) } }
    }
    val pickVictorian = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { repo.importImage(locationId, uri, PhotoKinds.VICTORIAN) }
    }

    // Re-measure: average GPS for up to 15 seconds, then replace the coordinates.
    LaunchedEffect(measuring) {
        if (!measuring) return@LaunchedEffect
        val avg = PositionAverager()
        measureStatus = "Hold still…"
        withTimeoutOrNull(15_000) {
            try {
                LocationTracker(context).fixes(1000).collect { l ->
                    avg.add(l)
                    val e = avg.estimate()
                    measureStatus = "Averaging ${e?.samples ?: 0} fixes, ${Fmt.accuracy(e?.accuracyM)}"
                    if ((e?.accuracyM ?: 99f) <= 3f && (e?.samples ?: 0) >= 5) throw StopMeasuring()
                }
            } catch (stop: StopMeasuring) {
            }
        }
        avg.estimate()?.let { e ->
            draft = draft?.copy(latitude = e.latitude, longitude = e.longitude, altitudeM = e.altitudeM, accuracyM = e.accuracyM)
            measureStatus = "Updated to ${Fmt.accuracy(e.accuracyM)}"
        } ?: run { measureStatus = "No GPS fix. Try again outdoors." }
        measuring = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(draft?.realName?.ifBlank { "Untitled" } ?: "", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete location") }
                },
            )
        },
    ) { padding ->
        val d = draft
        if (d == null) {
            Box(Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Photos
            SectionTitle("Photos")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(photos, key = { it.id }) { p ->
                    Box {
                        AsyncImage(
                            model = repo.mediaFile(p.fileName),
                            contentDescription = p.caption,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(110.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpenPhoto(p.id) },
                        )
                        val markers = com.unquietmile.app.data.SurveyRepository.decodeMarkers(p.markersJson).size
                        val label = listOfNotNull(
                            if (p.kind == PhotoKinds.VICTORIAN) "Victorian" else null,
                            if (markers > 0) "$markers marked" else null,
                        ).joinToString(" · ")
                        if (label.isNotEmpty()) {
                            Text(
                                label, fontSize = 11.sp, color = Color.White,
                                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
            Text("Tap a photo to caption it or mark a window, doorway or rooftop for future AR.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAddPhotos) { Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("Take photos") }
                OutlinedButton(onClick = { pickReference.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, null); Spacer(Modifier.width(6.dp)); Text("From gallery")
                }
                OutlinedButton(onClick = { pickVictorian.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.Brush, null); Spacer(Modifier.width(6.dp)); Text("Victorian artwork")
                }
            }

            HorizontalDivider()
            SectionTitle("Workshop")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (photos.any { it.kind == PhotoKinds.VICTORIAN }) OutlinedButton(onClick = onArtwork) { Text("Before / after") }
                photos.firstOrNull { it.kind == PhotoKinds.REFERENCE && it.headingDeg != null }?.let { ref ->
                    OutlinedButton(onClick = { onAlign(ref.id) }) { Text("Retake lined up") }
                }
                OutlinedButton(onClick = onArLab) { Text("AR Lab here") }
            }
            if (arTests.isNotEmpty()) {
                arTests.take(6).forEach { t ->
                    Text(
                        "${com.unquietmile.app.lab.ArExperiments.byId[t.experiment]?.name ?: t.experiment}: ${com.unquietmile.app.data.ArRatings.label(t.rating)}" +
                            (if (t.notes.isNotBlank()) " · ${t.notes}" else "") + " · ${Fmt.date(t.testedAt)}",
                        style = MaterialTheme.typography.bodySmall, color = ratingColor(t.rating),
                    )
                }
            } else {
                Text("No AR experiments recorded here yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider()
            SectionTitle("Names")
            Field("Real-world name", d.realName) { draft = d.copy(realName = it) }
            Field("Fictional Victorian name (optional)", d.fictionalName) { draft = d.copy(fictionalName = it) }

            SectionTitle("Category")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Categories.all.forEach { c ->
                    FilterChip(
                        selected = d.category == c,
                        onClick = {
                            draft = d.copy(category = c, isPrivate = if (c == Categories.HOME) true else d.isPrivate)
                        },
                        label = { Text(c) },
                    )
                }
            }
            Field("Tags, comma separated (e.g. brick, clock, alley)", d.tags) { draft = d.copy(tags = it) }

            Card {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Private", fontWeight = FontWeight.Bold)
                        Text(
                            "Private places (like home) stay on this phone and are left out of exports unless you choose otherwise.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = d.isPrivate, onCheckedChange = { draft = d.copy(isPrivate = it) })
                }
            }

            HorizontalDivider()
            SectionTitle("Position")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${Fmt.coord(d.latitude)}, ${Fmt.coord(d.longitude)}")
                    Text(
                        "Camera faced ${Fmt.heading(d.headingDeg)}" + (d.elevationDeg?.let { ", tilt ${it.roundToInt()}°" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AccuracyBadge(d.accuracyM)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { measuring = true }, enabled = !measuring) {
                    Icon(Icons.Filled.MyLocation, null); Spacer(Modifier.width(6.dp)); Text("Re-measure here")
                }
                OutlinedButton(onClick = {
                    draft = d.copy(visitCount = d.visitCount + 1, lastVisitedAt = System.currentTimeMillis())
                }) { Icon(Icons.Filled.Replay, null); Spacer(Modifier.width(6.dp)); Text("Log a revisit") }
                if (d.latitude != null && d.longitude != null) {
                    OutlinedButton(onClick = {
                        val uri = Uri.parse("geo:${d.latitude},${d.longitude}?q=${d.latitude},${d.longitude}(${Uri.encode(d.realName)})")
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    }) { Icon(Icons.Filled.Map, null); Spacer(Modifier.width(6.dp)); Text("Open in Maps") }
                }
            }
            if (measureStatus.isNotEmpty()) Text(measureStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text(
                "Visited ${d.visitCount} time${if (d.visitCount == 1) "" else "s"} · last ${Fmt.date(d.lastVisitedAt)} · created ${Fmt.date(d.createdAt)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Arrival radius: ${d.arrivalRadiusM} m (${(d.arrivalRadiusM * 3.28084).roundToInt()} ft)")
            Slider(
                value = d.arrivalRadiusM.toFloat(),
                onValueChange = { draft = d.copy(arrivalRadiusM = (it / 5).roundToInt() * 5) },
                valueRange = 5f..200f,
            )
            Text(
                "How close the player must get for the game to count it as reached. 20–40 m suits most places; GPS is rarely better than ±5 m.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()
            SectionTitle("Notes")
            Field("Observations: what's here, what it feels like", d.observations, lines = 3) { draft = d.copy(observations = it) }
            Field("Suggested clue placement", d.cluePlacement, lines = 2) { draft = d.copy(cluePlacement = it) }
            Field("Safe public viewing area (where to stand)", d.safeViewingArea, lines = 2) { draft = d.copy(safeViewingArea = it) }
            Field("Accessibility and safety notes", d.safetyNotes, lines = 2) { draft = d.copy(safetyNotes = it) }

            HorizontalDivider()
            SectionTitle("Voice notes")
            VoiceNotes(locationId, notes)

            Spacer(Modifier.height(40.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this location?") },
            text = { Text("Its photos and voice notes will be deleted from the phone too. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    draft = null
                    repo.appScope.launch { repo.deleteLocation(locationId) }
                    onBack()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private class StopMeasuring : RuntimeException()

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Field(label: String, value: String, lines: Int = 1, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = lines == 1,
        minLines = lines,
    )
}

@Composable
private fun VoiceNotes(locationId: String, notes: List<VoiceNote>) {
    val context = LocalContext.current
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(context) }
    val player = remember { VoicePlayer() }
    var recordingId by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            player.stop()
            val id = recordingId
            val ms = recorder.stop()
            if (id != null && ms != null) {
                repo.appScope.launch { repo.addVoiceNote(VoiceNote(id, locationId, repo.audioPath(id), System.currentTimeMillis(), ms)) }
            }
        }
    }

    fun startRecording() {
        val id = UUID.randomUUID().toString()
        try {
            recorder.start(repo.prepareMediaFile(repo.audioPath(id)))
            recordingId = id
            error = null
        } catch (e: Exception) {
            error = "Couldn't start recording: ${e.message}"
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startRecording() else error = "Microphone permission is needed for voice notes."
    }

    notes.forEach { n ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                player.toggle(repo.mediaFile(n.fileName)) { playing = null }
                playing = player.playingPath
            }) {
                Icon(if (playing == repo.mediaFile(n.fileName).path) Icons.Filled.Stop else Icons.Filled.PlayArrow, contentDescription = "Play")
            }
            Text("${Fmt.date(n.recordedAt)} · ${Fmt.duration(n.durationMs)}", modifier = Modifier.weight(1f))
            IconButton(onClick = { scope.launch { repo.deleteVoiceNote(n) } }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete voice note")
            }
        }
    }
    val rec = recordingId
    OutlinedButton(onClick = {
        if (rec != null) {
            val ms = recorder.stop()
            recordingId = null
            if (ms != null) scope.launch {
                repo.addVoiceNote(VoiceNote(rec, locationId, repo.audioPath(rec), System.currentTimeMillis(), ms))
            } else {
                repo.mediaFile(repo.audioPath(rec)).delete()
            }
        } else if (context.hasPermission(Manifest.permission.RECORD_AUDIO)) {
            startRecording()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }) {
        Icon(if (rec != null) Icons.Filled.Stop else Icons.Filled.Mic, null)
        Spacer(Modifier.width(6.dp))
        Text(if (rec != null) "Stop recording" else "Record a voice note")
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
