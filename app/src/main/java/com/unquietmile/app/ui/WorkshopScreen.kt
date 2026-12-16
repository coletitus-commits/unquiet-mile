package com.unquietmile.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** The testing workshop: Lens, AR Laboratory, artwork, audio and backups. No story content. */
@Composable
fun WorkshopScreen(onSandbox: () -> Unit, onLens: () -> Unit, onAr: () -> Unit, onArtwork: () -> Unit, onAudio: () -> Unit, onBackup: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Workshop", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            "Test the camera, AR effects, artwork and sound at your surveyed places, without playing a case. Everything here uses placeholder content.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Entry(Icons.Filled.Visibility, "Mechanics Sandbox", "Every game mechanic to try on its own: Spectacles, lenses, creatures, combat, gear, puzzles, conversations, map, journal, rivals and developer controls. No story.", onSandbox)
        Entry(Icons.Filled.CameraAlt, "Cartographer's Lens", "Gothic camera looks: noir, sepia, cold, gaslight, fog, grain. Tune them and save presets.", onLens)
        Entry(Icons.Filled.Science, "AR Laboratory", "Try envelopes, lanterns, apparitions, gargoyles and more at any place, and record what works.", onAr)
        Entry(Icons.Filled.Brush, "Victorian artwork", "Before and after, crossfades, hotspots and lining up the camera with the original photo.", onArtwork)
        Entry(Icons.Filled.Headphones, "Audio bench", "Import narration, dialogue, ambience and music, then play them by hand, by distance or on arrival.", onAudio)
        Entry(Icons.Filled.SettingsBackupRestore, "Backup and restore", "Save everything to one file and bring it back on this or another phone.", onBackup)
    }
}

@Composable
private fun Entry(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
