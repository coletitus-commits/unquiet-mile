package com.unquietmile.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.DailyTotal
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

private const val MILE = 1609.344f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as UnquietApp }
    val scope = rememberCoroutineScope()
    val daily by app.prefs.dailyGoalM.collectAsStateWithLifecycle()
    val weekly by app.prefs.weeklyGoalM.collectAsStateWithLifecycle()
    val dev by app.prefs.devMode.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Goals", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("Daily goal: %.2f miles".format(Locale.US, daily / MILE))
            Slider(
                value = daily / MILE, valueRange = 0.25f..10f,
                onValueChange = { app.prefs.setDailyGoalM(((it * 4).roundToInt() / 4f) * MILE) },
            )
            Text("Weekly goal: %.1f miles".format(Locale.US, weekly / MILE))
            Slider(
                value = weekly / MILE, valueRange = 1f..60f,
                onValueChange = { app.prefs.setWeeklyGoalM(it.roundToInt() * MILE) },
            )
            Text(
                "Missing a goal never blocks the story. Goals only shape optional bonuses and your streak.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()
            Text("Reliable tracking", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                "Tracking keeps running with the screen locked. If walks ever stop early, set this app's battery use to \"Unrestricted\".",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }
            }) { Text("Open app battery settings") }

            HorizontalDivider()
            Card {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Developer mode")
                        Text(
                            "Adds simulation tools for testing. Simulated distance is stored separately and never counts toward your real statistics.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = dev, onCheckedChange = { app.prefs.setDevMode(it) })
                }
            }
            if (dev) {
                Text("Simulate walking", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.25f, 1f).forEach { miles ->
                        OutlinedButton(onClick = {
                            scope.launch {
                                val dao = app.database.trackingDao()
                                val day = LocalDate.now().toString()
                                val cur = dao.getDay(day) ?: DailyTotal(day)
                                dao.upsertDay(cur.copy(simulatedM = cur.simulatedM + miles * MILE))
                            }
                        }) { Text("+$miles mi simulated") }
                    }
                }
            }
        }
    }
}
