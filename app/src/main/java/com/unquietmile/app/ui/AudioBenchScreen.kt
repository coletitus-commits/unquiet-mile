package com.unquietmile.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.AudioCue
import com.unquietmile.app.data.AudioKinds
import com.unquietmile.app.data.AudioTriggers
import com.unquietmile.app.lab.ArExperiments
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioBenchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as UnquietApp
    val audio = app.audio
    val lab = rememberLabDao()
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val cues by audio.cues.collectAsStateWithLifecycle()
    val now by audio.now.collectAsStateWithLifecycle()
    val log by audio.log.collectAsStateWithLifecycle()
    val triggersOn by audio.triggersOn.collectAsStateWithLifecycle()
    val gap by audio.minGapMin.collectAsStateWithLifecycle()
    val locations by repo.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    var status by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) scope.launch {
            var ok = 0
            for (u in uris) runCatching { audio.import(u) }.onSuccess { ok++; editing = it.id }.onFailure { status = "Import failed: ${it.message}" }
            if (ok > 0) status = "Imported $ok sound${if (ok == 1) "" else "s"}."
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Audio bench") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Text("Now playing", fontWeight = FontWeight.Bold)
                        Text("Voice: ${now.voice ?: "—"}")
                        Text("Ambience: ${now.ambient ?: "—"}")
                        Text("Music: ${now.music ?: "—"}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { audio.replayLast() }, enabled = now.lastVoiceCueId != null) {
                                Icon(Icons.Filled.Replay, null); Spacer(Modifier.width(4.dp)); Text("Replay last line")
                            }
                            OutlinedButton(onClick = { audio.stopAll() }) { Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(4.dp)); Text("Stop all") }
                        }
                    }
                }
            }
            item {
                Button(onClick = { importer.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Import audio files…")
                }
                status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                Text(
                    "MP3, M4A, OGG or WAV from ElevenLabs, Drive or Downloads. Names containing \"ambience\", \"music\" or \"dialogue\" are sorted automatically; you can change it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Play triggers on walks", fontWeight = FontWeight.Bold)
                                Text("Distance and arrival sounds play during an expedition, even with the screen locked.", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(triggersOn, { audio.setTriggersOn(it) })
                        }
                        Text("Narration frequency: at most one triggered line every $gap min")
                        Slider(value = gap.toFloat(), onValueChange = { audio.setMinGapMin(it.roundToInt()) }, valueRange = 0f..30f, steps = 29)
                    }
                }
            }
            if (cues.isEmpty()) item { Text("No sounds yet.", modifier = Modifier.padding(vertical = 16.dp)) }
            items(cues, key = { it.id }) { c ->
                val playing = now.voice == c.title || now.ambient == c.title || now.music == c.title
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { if (playing) audio.stopAll() else audio.play(c) }) {
                                Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, "Play", modifier = Modifier.size(30.dp))
                            }
                            Column(Modifier.weight(1f).clickable { editing = if (editing == c.id) null else c.id }) {
                                Text(c.title, fontWeight = FontWeight.Bold)
                                Text(
                                    "${AudioKinds.label(c.kind)} · ${triggerSummary(c, locations.firstOrNull { it.id == c.locationId }?.realName)}" +
                                        if (c.durationMs > 0) " · ${Fmt.duration(c.durationMs)}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (!c.enabled) Text("off", color = Palette.Rust)
                        }
                        if (editing == c.id) CueEditor(c, locations.map { it.id to it.realName }, onSave = { scope.launch { lab.upsertCue(it) } },
                            onDelete = { scope.launch { audio.delete(c); editing = null } })
                    }
                }
            }
            if (log.isNotEmpty()) {
                item { HorizontalDivider(); Text("Recently played", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
                items(log) { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            item { Spacer(Modifier.size(24.dp)) }
        }
    }
}

private fun triggerSummary(c: AudioCue, place: String?) = when (c.trigger) {
    AudioTriggers.DISTANCE -> "every ${c.everyM} m walked"
    AudioTriggers.PLACE -> "on arriving at ${place ?: "(choose a place)"}"
    AudioTriggers.AR -> "with AR: ${ArExperiments.byId[c.arExperiment]?.name ?: "(choose)"}"
    else -> "by hand" + (place?.let { " · linked to $it" } ?: "")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CueEditor(c: AudioCue, places: List<Pair<String, String>>, onSave: (AudioCue) -> Unit, onDelete: () -> Unit) {
    var title by remember(c.id) { mutableStateOf(c.title) }
    var placeMenu by remember { mutableStateOf(false) }
    var arMenu by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(title, { title = it; onSave(c.copy(title = it)) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Type", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AudioKinds.all.forEach { k -> FilterChip(selected = c.kind == k, onClick = { onSave(c.copy(kind = k)) }, label = { Text(AudioKinds.label(k)) }) }
        }
        Text("Plays", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AudioTriggers.all.forEach { t -> FilterChip(selected = c.trigger == t, onClick = { onSave(c.copy(trigger = t)) }, label = { Text(AudioTriggers.label(t)) }) }
        }
        Column {
            OutlinedButton(onClick = { placeMenu = true }) { Text("Place: " + (places.firstOrNull { it.first == c.locationId }?.second ?: "none")) }
            DropdownMenu(placeMenu, { placeMenu = false }) {
                DropdownMenuItem(text = { Text("None") }, onClick = { onSave(c.copy(locationId = null)); placeMenu = false })
                places.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { onSave(c.copy(locationId = id)); placeMenu = false }) }
            }
        }
        when (c.trigger) {
            AudioTriggers.DISTANCE -> {
                Text("Every ${c.everyM} m (${(c.everyM * 3.28084).roundToInt()} ft) walked")
                Slider(value = c.everyM.toFloat(), onValueChange = { onSave(c.copy(everyM = (it / 50).roundToInt() * 50)) }, valueRange = 50f..3200f)
            }
            AudioTriggers.PLACE -> {
                Text("Within ${c.radiusM} m (${(c.radiusM * 3.28084).roundToInt()} ft) of the place")
                Slider(value = c.radiusM.toFloat(), onValueChange = { onSave(c.copy(radiusM = (it / 5).roundToInt() * 5)) }, valueRange = 10f..150f)
            }
            AudioTriggers.AR -> Column {
                OutlinedButton(onClick = { arMenu = true }) { Text("Experiment: " + (ArExperiments.byId[c.arExperiment]?.name ?: "choose")) }
                DropdownMenu(arMenu, { arMenu = false }) {
                    ArExperiments.all.filter { it.available }.forEach { x ->
                        DropdownMenuItem(text = { Text(x.name) }, onClick = { onSave(c.copy(arExperiment = x.id)); arMenu = false })
                    }
                }
            }
        }
        if (c.trigger == AudioTriggers.DISTANCE || c.trigger == AudioTriggers.PLACE) {
            Text("Don't repeat within ${c.cooldownMin} min")
            Slider(value = c.cooldownMin.toFloat(), onValueChange = { onSave(c.copy(cooldownMin = it.roundToInt())) }, valueRange = 0f..120f)
        }
        Text("Volume ${(c.volume * 100).roundToInt()}%")
        Slider(value = c.volume, onValueChange = { onSave(c.copy(volume = it)) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Loop", modifier = Modifier.weight(1f)); Switch(c.loop, { onSave(c.copy(loop = it)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Enabled", modifier = Modifier.weight(1f)); Switch(c.enabled, { onSave(c.copy(enabled = it)) })
        }
        OutlinedButton(onClick = onDelete) { Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(4.dp)); Text("Delete sound") }
    }
}
