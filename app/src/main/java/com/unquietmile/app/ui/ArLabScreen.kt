package com.unquietmile.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.ArRatings
import com.unquietmile.app.lab.ArExperiments
import kotlinx.coroutines.launch

@Composable
fun rememberLabDao(): com.unquietmile.app.data.LabDao {
    val context = LocalContext.current
    return remember { (context.applicationContext as UnquietApp).database.labDao() }
}

/** Pick a place and an experiment; see what has been tried where. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArLabScreen(initialLocationId: String?, onBack: () -> Unit, onRun: (locationId: String?, experiment: String) -> Unit) {
    val repo = rememberRepository()
    val lab = rememberLabDao()
    val scope = rememberCoroutineScope()
    val here by rememberCurrentLocation()
    val locations by repo.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    val results by remember { lab.observeArTests() }.collectAsStateWithLifecycle(initialValue = emptyList())
    var placeId by rememberSaveable { mutableStateOf(initialLocationId) }
    var menu by remember { mutableStateOf(false) }

    // Nearest places first, so "the one I'm standing at" is at the top.
    val sorted = remember(locations, here) {
        val h = here
        if (h == null) locations else locations.sortedBy { l ->
            if (l.latitude == null || l.longitude == null) Float.MAX_VALUE else FloatArray(1).also {
                android.location.Location.distanceBetween(h.latitude, h.longitude, l.latitude, l.longitude, it)
            }[0]
        }
    }
    val place = locations.firstOrNull { it.id == placeId }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("AR Laboratory") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Place", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Column {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(place?.realName ?: "No place: wherever I'm standing")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("No place: wherever I'm standing") }, onClick = { placeId = null; menu = false })
                        sorted.forEach { l ->
                            val dist = here?.let { h ->
                                if (l.latitude == null || l.longitude == null) null else FloatArray(1).also {
                                    android.location.Location.distanceBetween(h.latitude, h.longitude, l.latitude, l.longitude, it)
                                }[0]
                            }
                            DropdownMenuItem(
                                text = { Text(l.realName + (dist?.let { " · ${Fmt.distance(it)}" } ?: "")) },
                                onClick = { placeId = l.id; menu = false },
                            )
                        }
                    }
                }
                Text(
                    "Experiments are pinned to the direction the place was photographed, or to a marker you drew on its photo. " +
                        "With no place, point the camera and tap \"Pin here\".",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { Text("Experiments", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
            items(ArExperiments.all, key = { it.id }) { x ->
                val tried = results.filter { it.experiment == x.id && (placeId == null || it.locationId == placeId) }
                Card(
                    Modifier.fillMaxWidth().then(if (x.available) Modifier.clickable { onRun(placeId, x.id) } else Modifier),
                    colors = if (x.available) CardDefaults.cardColors() else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(x.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                                color = if (x.available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (tried.isNotEmpty()) {
                                val last = tried.first()
                                Text(ArRatings.label(last.rating), color = ratingColor(last.rating), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Text(x.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!x.available) Text("Coming in ${x.comingIn}", style = MaterialTheme.typography.labelSmall, color = Palette.BrassDim)
                    }
                }
            }
            val shown = results.filter { placeId == null || it.locationId == placeId }
            if (shown.isNotEmpty()) {
                item { Text("Results", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
                items(shown.take(100), key = { it.id }) { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${ArExperiments.byId[r.experiment]?.name ?: r.experiment}: ${ArRatings.label(r.rating)}", color = ratingColor(r.rating))
                            Text(
                                listOfNotNull(locations.firstOrNull { it.id == r.locationId }?.realName, Fmt.date(r.testedAt), r.notes.ifBlank { null }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { scope.launch { lab.deleteArTest(r.id) } }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                }
            }
        }
    }
}

fun ratingColor(r: String) = when (r) {
    ArRatings.WORKS -> Palette.Verdigris
    ArRatings.SHAKY -> Palette.Amber
    else -> Palette.Rust
}
