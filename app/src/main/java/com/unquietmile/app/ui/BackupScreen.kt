package com.unquietmile.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.unquietmile.app.backup.BackupInfo
import com.unquietmile.app.backup.BackupManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var made by remember { mutableStateOf<File?>(null) }
    var pending by remember { mutableStateOf<Pair<Uri, BackupInfo>?>(null) }

    fun makeBackup(then: (File) -> Unit) = scope.launch {
        working = true; status = "Building backup…"
        runCatching {
            val f = File(context.cacheDir, "backups/${BackupManager.fileName()}")
            f.parentFile?.listFiles()?.forEach { it.delete() }
            BackupManager.create(context, f); f
        }.onSuccess { f ->
            made = f
            status = "Backup ready (${"%.1f".format(Locale.US, f.length() / 1_048_576.0)} MB)."
            then(f)
        }.onFailure { status = "Backup failed: ${it.message}" }
        working = false
    }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val f = made
        if (uri != null && f != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } } }.isSuccess
            }
            status = if (ok) "Saved. Keep it somewhere safe, like Google Drive." else "Couldn't save the file."
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching { BackupManager.inspect(context, uri) }
                .onSuccess { pending = uri to it }
                .onFailure { status = it.message }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Backup and restore") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Back up everything", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "One ZIP with all your places, full-size photos, artwork, voice notes, walks, AR results, imported audio, Lens presets and settings, private places included. " +
                    "App updates keep your data anyway; a backup protects you if the phone is lost or the app is ever uninstalled.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(enabled = !working, onClick = { makeBackup { saver.launch(it.name) } }, modifier = Modifier.fillMaxWidth()) { Text("Back up and save to phone…") }
            OutlinedButton(enabled = !working, onClick = {
                makeBackup { f ->
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, "Send backup to…"))
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Back up and send to Drive…") }
            if (working) CircularProgressIndicator()
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

            HorizontalDivider()
            Text("Restore", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "Replaces everything on this phone with a backup. The app makes a safety copy of the current data first, then restarts.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(enabled = !working, onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Restore from backup…")
            }
        }
    }

    pending?.let { (uri, info) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = { Text("Made ${info.createdAt.take(16).replace('T', ' ')} UTC by version ${info.appVersion}. Everything currently in the app will be replaced. The app will restart; if it just closes, open it again.") },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        working = true; status = "Restoring…"
                        runCatching { BackupManager.restore(context, uri) }.onFailure { status = "Restore failed: ${it.message}. Close and reopen the app; a safety copy of your previous data was kept."; working = false }
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}
