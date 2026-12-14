package com.unquietmile.app.ui

import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.data.SurveyPhoto

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationListScreen(
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    onMap: () -> Unit,
    onExport: () -> Unit,
) {
    val repo = rememberRepository()
    val locations by repo.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    val photos by repo.allPhotos.collectAsStateWithLifecycle(initialValue = emptyList())
    val cover = remember(photos) {
        photos.groupBy { it.locationId }.mapValues { (_, list) -> list.firstOrNull { it.kind == "reference" } ?: list.first() }
    }
    val photoCounts = remember(photos) { photos.groupingBy { it.locationId }.eachCount() }
    val here by rememberCurrentLocation()
    var query by rememberSaveable { mutableStateOf("") }
    var sortByDistance by rememberSaveable { mutableStateOf(false) }

    val shown = remember(locations, query, sortByDistance, here) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) locations else locations.filter {
            listOf(it.realName, it.fictionalName, it.category, it.tags, it.observations).any { f -> f.lowercase().contains(q) }
        }
        val h = here
        if (sortByDistance && h != null) filtered.sortedBy { distanceTo(h, it) ?: Float.MAX_VALUE } else filtered
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Location Creator", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${locations.size} places surveyed · ${photos.size} photos",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onMap) { Icon(Icons.Filled.Map, contentDescription = "Map") }
                    IconButton(onClick = onExport) { Icon(Icons.Filled.Archive, contentDescription = "Export or import") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(Icons.Filled.AddLocationAlt, contentDescription = null) },
                text = { Text("Register location here") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        placeholder = { Text("Search names, notes, tags") },
                    )
                    Spacer(Modifier.width(8.dp))
                    androidx.compose.material3.FilterChip(
                        selected = sortByDistance,
                        onClick = { sortByDistance = !sortByDistance },
                        label = { Text("Nearest") },
                    )
                }
            }
            if (locations.isEmpty()) {
                item {
                    Text(
                        "No places yet.\n\nWalk somewhere interesting, tap \"Register location here\", and take a few photos " +
                            "from different angles. Wait until the accuracy badge turns green for the best coordinates.",
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp, start = 16.dp, end = 16.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(shown, key = { it.id }) { loc ->
                LocationRow(loc, cover[loc.id], photoCounts[loc.id] ?: 0, here?.let { distanceTo(it, loc) }) { onOpen(loc.id) }
            }
        }
    }
}

fun distanceTo(here: Location, loc: SurveyLocation): Float? {
    val lat = loc.latitude ?: return null
    val lon = loc.longitude ?: return null
    val out = FloatArray(1)
    Location.distanceBetween(here.latitude, here.longitude, lat, lon, out)
    return out[0]
}

@Composable
private fun LocationRow(loc: SurveyLocation, cover: SurveyPhoto?, photoCount: Int, distance: Float?, onClick: () -> Unit) {
    val repo = rememberRepository()
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (cover != null) {
                    AsyncImage(
                        model = repo.mediaFile(cover.fileName),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (loc.isPrivate) {
                        Icon(Icons.Filled.Lock, contentDescription = "Private", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(loc.realName.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (loc.fictionalName.isNotBlank()) {
                    Text(loc.fictionalName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    listOfNotNull(
                        loc.category,
                        "$photoCount photo${if (photoCount == 1) "" else "s"}",
                        Fmt.accuracy(loc.accuracyM),
                        distance?.let { Fmt.distance(it) + " away" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}
