package com.unquietmile.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.lens.LensCameraLayer
import com.unquietmile.app.lens.LensLooks
import com.unquietmile.app.lens.LensSettings
import com.unquietmile.app.lens.LensSnapshot
import com.unquietmile.app.lens.rememberCameraPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun rememberLensStore() = (LocalContext.current.applicationContext as UnquietApp).lens

/** The free-standing Cartographer's Lens: looks, per-effect sliders, presets, compare and snapshots. */
@Composable
fun LabLensScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = rememberLensStore()
    val scope = rememberCoroutineScope()
    val settings by store.current.collectAsStateWithLifecycle()
    val currentName by store.currentName.collectAsStateWithLifecycle()
    val userPresets by store.presets.collectAsStateWithLifecycle()
    var compare by remember { mutableStateOf(false) }
    var showTune by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val preview = rememberCameraPreview()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LensCameraLayer(preview, settings, compare)

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text("Cartographer's Lens", color = Palette.Brass, fontSize = 20.sp)
                    Text(if (compare) "Unmodified camera" else currentName, color = Color.White, fontSize = 13.sp)
                }
                IconButton(onClick = { showTune = !showTune }) { Icon(Icons.Filled.Tune, "Adjust", tint = if (showTune) Palette.Brass else Color.White) }
            }
            toast?.let {
                Text(it, color = Color.White, modifier = Modifier.align(Alignment.CenterHorizontally)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
                androidx.compose.runtime.LaunchedEffect(it) { delay(2500); toast = null }
            }
            Spacer(Modifier.weight(1f))

            if (showTune) TunePanel(
                settings, onChange = { store.setCurrent(it, "Custom") }, onSave = { saving = true },
                onDelete = if (userPresets.any { it.name == currentName }) ({ deleting = currentName }) else null,
            )

            // Looks
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (LensLooks.builtIn + userPresets).forEach { p ->
                    FilterChip(
                        selected = currentName == p.name && !compare,
                        onClick = { store.setCurrent(p.settings, p.name) },
                        label = { Text(p.name) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.45f), labelColor = Color.White),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
            ) {
                // Hold to see the unmodified camera.
                Box(
                    Modifier.size(64.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape)
                        .pointerInput(Unit) { detectTapGestures(onPress = { compare = true; tryAwaitRelease(); compare = false }) },
                    contentAlignment = Alignment.Center,
                ) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Filled.Compare, null, tint = Color.White); Text("Hold", color = Color.White, fontSize = 10.sp) } }
                IconButton(
                    onClick = {
                        scope.launch {
                            val name = runCatching { LensSnapshot.save(context, preview, settings) }.getOrNull()
                            toast = if (name != null) "Saved to Pictures/Unquiet Mile" else "Couldn't save the picture"
                        }
                    },
                    modifier = Modifier.size(76.dp).background(Palette.Brass, CircleShape),
                ) { Icon(Icons.Filled.PhotoCamera, "Snapshot", tint = Palette.Ink, modifier = Modifier.size(34.dp)) }
                Spacer(Modifier.size(64.dp))
            }
        }
    }

    if (saving) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Save preset") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { store.savePreset(name, settings); saving = false; toast = "Preset saved" }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
        )
    }
    deleting?.let { n ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"$n\"?") },
            confirmButton = { TextButton(onClick = { store.deletePreset(n); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }
}

@Composable
fun TunePanel(s: LensSettings, onChange: (LensSettings) -> Unit, onSave: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = 300.dp).padding(horizontal = 8.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        @Composable
        fun row(label: String, v: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> LensSettings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.width(78.dp))
                Slider(value = v, onValueChange = { onChange(set(it)) }, valueRange = range, modifier = Modifier.weight(1f))
            }
        }
        row("Colour", s.saturation, 0f..1.5f) { s.copy(saturation = it) }
        row("Sepia", s.sepia, 0f..1f) { s.copy(sepia = it) }
        row("Cold/warm", s.warmth, -1f..1f) { s.copy(warmth = it) }
        row("Contrast", s.contrast, 0.6f..2f) { s.copy(contrast = it) }
        row("Darkness", s.darkness, 0f..1f) { s.copy(darkness = it) }
        row("Fog", s.fog, 0f..1f) { s.copy(fog = it) }
        row("Grain", s.grain, 0f..1f) { s.copy(grain = it) }
        row("Vignette", s.vignette, 0f..1f) { s.copy(vignette = it) }
        row("Gaslight", s.flicker, 0f..1f) { s.copy(flicker = it) }
        row("Engraving", s.engraving, 0f..1f) { s.copy(engraving = it) }
        Row {
            TextButton(onClick = { onChange(LensSettings()) }) { Text("Reset") }
            if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete preset") }
            Spacer(Modifier.weight(1f))
            if (onSave != null) TextButton(onClick = onSave) { Text("Save as preset…") }
        }
    }
}
