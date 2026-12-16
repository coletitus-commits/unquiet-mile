package com.unquietmile.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.export.ExportOptions
import com.unquietmile.app.export.LocationArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()
    val locations by repo.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    val photos by repo.allPhotos.collectAsStateWithLifecycle(initialValue = emptyList())

    var includePrivate by remember { mutableStateOf(false) }
    var includeVoice by remember { mutableStateOf(true) }
    var resize by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var exported by remember { mutableStateOf<File?>(null) }
    var chosen by remember { mutableStateOf<Set<String>?>(null) }
    var choosing by remember { mutableStateOf(false) }

    val privateCount = locations.count { it.isPrivate }
    val shareable = locations.count { (includePrivate || !it.isPrivate) && (chosen == null || it.id in chosen!!) }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val file = exported
        if (uri != null && file != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                }.isSuccess
            }
            status = if (ok) "Saved." else "Couldn't save the file."
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            working = true
            status = "Importing…"
            status = runCatching { LocationArchive.import(context, repo, uri) }.fold(
                onSuccess = { r ->
                    "Imported ${r.locations} locations, ${r.photos} photos and ${r.voiceNotes} voice notes." +
                        if (r.skippedFiles > 0) " ${r.skippedFiles} entries had no file and were skipped." else ""
                },
                onFailure = { "Import failed: ${it.message}" },
            )
            working = false
        }
    }

    fun share(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Send location archive"))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Export and import") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Export a ZIP", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "Creates one ZIP with every photo, a manifest.json describing each place, a map file and a README. " +
                    "You can upload the ZIP straight to ChatGPT, or keep it as a backup.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("$shareable of ${locations.size} locations, ${photos.size} photos on the phone.", fontWeight = FontWeight.Bold)

            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleRow("Include private locations ($privateCount)", "Off by default so your home is never shared by accident.", includePrivate) { includePrivate = it; exported = null }
                    ToggleRow("Include voice notes", null, includeVoice) { includeVoice = it; exported = null }
                    ToggleRow("Shrink photos for upload", "Max 2048 px. Turn off for a full-quality backup.", resize) { resize = it; exported = null }
                    ToggleRow("Only some places", if (chosen == null) "Off: every place is included." else "${chosen!!.size} chosen", chosen != null) {
                        chosen = if (it) emptySet() else null; choosing = it; exported = null
                    }
                    if (chosen != null) {
                        TextButton(onClick = { choosing = !choosing }) { Text(if (choosing) "Hide list" else "Choose places…") }
                        if (choosing) locations.forEach { l ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = l.id in chosen!!, onCheckedChange = { on ->
                                    chosen = if (on) chosen!! + l.id else chosen!! - l.id; exported = null
                                })
                                Text(l.realName + if (l.isPrivate) " (private)" else "")
                            }
                        }
                    }
                }
            }

            Button(
                enabled = !working && shareable > 0,
                onClick = {
                    scope.launch {
                        working = true
                        status = "Building ZIP…"
                        runCatching {
                            LocationArchive.export(context, repo, ExportOptions(includePrivate, includeVoice, resize, onlyIds = chosen))
                        }.onSuccess {
                            exported = it
                            status = "Ready: ${it.name} (${"%.1f".format(Locale.US, it.length() / 1_048_576.0)} MB)"
                        }.onFailure {
                            status = "Export failed: ${it.message}"
                        }
                        working = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Create ZIP") }

            exported?.let { file ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { share(file) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Share, null); Spacer(Modifier.width(6.dp)); Text("Share…")
                    }
                    OutlinedButton(onClick = { saveLauncher.launch(file.name) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text("Save to phone")
                    }
                }
                Text(
                    "Share sends it to Drive, Gmail, ChatGPT and so on. Save to phone puts it in Downloads or any folder you pick.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (working) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

            HorizontalDivider()
            Text("Import", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "Load a ZIP made by this app (for example a backup, or one from another phone), or a manifest.json that has " +
                    "been edited elsewhere. Places with the same id are updated; new ones are added. Nothing is deleted.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                enabled = !working,
                onClick = { importLauncher.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "text/plain")) },
                modifier = Modifier.fillMaxWidth(),
            ) { Icon(Icons.Filled.FileOpen, null); Spacer(Modifier.width(6.dp)); Text("Import ZIP or manifest…") }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
