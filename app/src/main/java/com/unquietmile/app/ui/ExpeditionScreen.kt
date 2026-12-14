package com.unquietmile.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.ExpeditionStatus
import com.unquietmile.app.tracking.ExpeditionControl
import com.unquietmile.app.tracking.FixVerdict
import com.unquietmile.app.tracking.TrackingHub
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpeditionScreen(onSettings: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as UnquietApp }
    val dao = remember { app.database.trackingDao() }
    val scope = rememberCoroutineScope()

    val live by TrackingHub.live.collectAsStateWithLifecycle()
    val open by remember { dao.observeOpenExpedition() }.collectAsStateWithLifecycle(initialValue = null)
    val expeditions by remember { dao.observeExpeditions() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val days by remember { dao.observeDays() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val dailyGoal by app.prefs.dailyGoalM.collectAsStateWithLifecycle()
    val weeklyGoal by app.prefs.weeklyGoalM.collectAsStateWithLifecycle()
    val devMode by app.prefs.devMode.collectAsStateWithLifecycle()
    val stats = remember(days, expeditions, dailyGoal) { Stats.compute(days, expeditions, dailyGoal) }


    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        ExpeditionControl.start(context)
    }
    fun begin() {
        val wanted = buildList {
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filterNot { context.hasPermission(it) }
        if (wanted.isEmpty()) ExpeditionControl.start(context) else permissions.launch(wanted.toTypedArray())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Expeditions", style = MaterialTheme.typography.titleLarge) },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val l = live
                        val o = open
                        when {
                            l != null -> {
                                Text("Expedition under way", color = MaterialTheme.colorScheme.primary)
                                BigMiles(l.distanceM)
                                Text("${"%,d".format(l.steps)} steps · ${Fmt.duration(l.movingMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AccuracyBadge(l.accuracyM)
                                    Spacer(Modifier.width(8.dp))
                                    Text(verdictText(l.verdict, l.stepSensor), style = MaterialTheme.typography.bodySmall)
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { ExpeditionControl.pause(context) }) {
                                        Icon(Icons.Filled.Pause, null); Spacer(Modifier.width(6.dp)); Text("Pause")
                                    }
                                    Button(onClick = { scope.launch { ExpeditionControl.finish(context) } }) {
                                        Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(6.dp)); Text("Finish")
                                    }
                                }
                            }
                            o != null && o.status == ExpeditionStatus.PAUSED -> {
                                Text("Expedition paused", color = MaterialTheme.colorScheme.primary)
                                BigMiles(o.distanceM)
                                Text("${"%,d".format(o.steps)} steps · ${Fmt.duration(o.movingMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = { begin() }) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Resume") }
                                    OutlinedButton(onClick = { scope.launch { ExpeditionControl.finish(context) } }) {
                                        Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(6.dp)); Text("Finish")
                                    }
                                }
                            }
                            else -> {
                                Text("The streets are waiting.", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { begin() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                    Icon(Icons.Filled.DirectionsWalk, null); Spacer(Modifier.width(8.dp)); Text("Begin expedition", fontSize = 18.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Walking and running count the same. Only distance matters. You can lock the phone and play music.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                GoalBar("Today", stats.todayM, dailyGoal.toDouble())
                Spacer(Modifier.height(8.dp))
                GoalBar("This week", stats.weekM, weeklyGoal.toDouble())
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Ledger", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        StatRow("Lifetime distance", Fmt.miles(stats.lifetimeM))
                        StatRow("Lifetime steps", "%,d".format(stats.lifetimeSteps))
                        StatRow("Expeditions completed", "${stats.completed}")
                        StatRow("Goal streak", "${stats.streakDays} day${if (stats.streakDays == 1) "" else "s"}")
                        StatRow("Days walked, last 30", "${stats.activeDays30}")
                        StatRow("Best day", if (stats.bestDayM > 0) "${Fmt.miles(stats.bestDayM)} (${stats.bestDay})" else "—")
                        StatRow("Longest expedition", if (stats.longestM > 0) Fmt.miles(stats.longestM) else "—")
                        if (devMode && stats.simulatedM > 0) {
                            StatRow("Simulated (developer, not counted)", Fmt.miles(stats.simulatedM))
                        }
                    }
                }
            }

            val finished = expeditions.filter { it.status == ExpeditionStatus.FINISHED }
            if (finished.isNotEmpty()) {
                item { Text("Past expeditions", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
                items(finished.take(50), key = { it.id }) { e ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(Fmt.date(e.startedAt))
                            Text("${"%,d".format(e.steps)} steps · ${Fmt.duration(e.movingMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(Fmt.miles(e.distanceM), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private fun verdictText(v: FixVerdict?, steps: Boolean): String = when (v) {
    null -> "Waiting for GPS…"
    FixVerdict.ANCHOR -> "GPS locked"
    FixVerdict.COUNTED -> "Counting distance"
    FixVerdict.TOO_SMALL -> "Holding steady (ignoring GPS jitter)"
    FixVerdict.INACCURATE -> "Weak GPS, waiting for a better fix"
    FixVerdict.TOO_FAST -> "Vehicle speed, not counted"
    FixVerdict.NO_STEPS -> if (steps) "Moving without steps, not counted" else "Not counted"
}

@Composable
private fun BigMiles(m: Double) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text("%.2f".format(Locale.US, m / 1609.344), fontSize = 56.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text("miles", modifier = Modifier.padding(bottom = 12.dp))
    }
}

@Composable
private fun GoalBar(label: String, doneM: Double, goalM: Double) {
    Column {
        Row {
            Text(label, modifier = Modifier.weight(1f))
            Text("${Fmt.miles(doneM)} of ${Fmt.miles(goalM)}", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { if (goalM > 0) (doneM / goalM).toFloat().coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth().height(8.dp),
        )
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}
