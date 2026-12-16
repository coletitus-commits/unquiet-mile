package com.unquietmile.app.ui.sandbox

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.sandbox.Move
import com.unquietmile.app.sandbox.Sandbox
import com.unquietmile.app.sandbox.SandboxRules
import com.unquietmile.app.sandbox.Tuning
import com.unquietmile.app.story.a
import com.unquietmile.app.story.objs
import com.unquietmile.app.story.s
import com.unquietmile.app.ui.LocalCaseManager
import com.unquietmile.app.ui.Palette
import com.unquietmile.app.ui.StoryScaffold
import com.unquietmile.app.ui.rememberCurrentLocation
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Presentation-only optics settings, shared by every sandbox screen for this run of the app. */
object SandboxOptics { val ui = OpticsUi() }

@Composable
fun rememberSandbox(): Sandbox {
    val context = LocalContext.current
    return remember { (context.applicationContext as UnquietApp).sandbox }
}

/** Runs [content] against the sandbox's separate story engine, so shared story screens never touch the real case. */
@Composable
fun SandboxScope(content: @Composable () -> Unit) {
    val sb = rememberSandbox()
    LaunchedEffect(Unit) { sb.ensureReady() }
    CompositionLocalProvider(LocalCaseManager provides sb.cases, LocalOptics provides SandboxOptics.ui, content = content)
}

/** Where each sandbox screen leads. */
class SandboxNav(
    val go: (String) -> Unit,
    val back: () -> Unit,
)

/** How honest each mechanic is on this phone. */
enum class Kind(val label: String, val color: Color) {
    REAL("Real", Palette.Verdigris),
    CAMERA("Real camera, simulated AR", Palette.Amber),
    PHOTO("Photo-based", Palette.BrassDim),
    SIMULATED("Simulated", Palette.Rust),
    COMING("Coming next", Color.Gray),
}

private data class Feature(val n: Int, val title: String, val text: String, val kinds: List<Kind>, val route: String?)

private val features = listOf(
    Feature(1, "Free exploration", "Walk anywhere. Every 250 m may surface a test anomaly.", listOf(Kind.REAL), "sb/explore"),
    Feature(2, "Penumbral Spectacles", "Lower them over the live camera: transitions, goggles, the Veil.", listOf(Kind.REAL), "sb/spectacles"),
    Feature(3, "Experimental lenses", "Nine lenses to compare; three reveal hidden marks.", listOf(Kind.REAL), "sb/spectacles"),
    Feature(4, "Environmental transformations", "Ordinary photos turning into their darker counterparts.", listOf(Kind.PHOTO), "sb/transform"),
    Feature(5, "AR creatures", "Animated creatures pinned to a compass direction over the camera.", listOf(Kind.CAMERA, Kind.COMING), "sb/creatures"),
    Feature(6, "Conversations", "Choices, reactions, and characters who remember you.", listOf(Kind.REAL), "sb/explore#talk"),
    Feature(7, "Combat", "Strike, defend, identify, cast, banish or retreat. Tunable.", listOf(Kind.CAMERA), "sb/creatures"),
    Feature(8, "Investigative equipment", "Compass, lantern, disruptor, watch and codex. Buy or grant.", listOf(Kind.REAL), "sb/kit"),
    Feature(9, "Interactive objects", "Letters, artifacts, hidden symbols and a doorway.", listOf(Kind.PHOTO), "sb/explore#objects"),
    Feature(10, "Puzzles", "Ciphers, riddles, logic, ordering and number puzzles.", listOf(Kind.REAL), "sb/explore#puzzles"),
    Feature(11, "Antique map", "Your sandbox places, distances and discoveries on an old-paper map.", listOf(Kind.REAL), "sb/map"),
    Feature(12, "Field journal", "Creatures, evidence, letters and your own observations.", listOf(Kind.REAL), "sb/journal"),
    Feature(13, "Exercise mechanics", "Distance, sovereigns, the shop and your weekly commitment.", listOf(Kind.REAL), "sb/ledger"),
    Feature(14, "Rival detectives", "An opt-in league of five fictional rivals and their letters.", listOf(Kind.SIMULATED), "sb/ledger"),
    Feature(15, "Location Creator", "Put each test place on one of your own surveyed locations.", listOf(Kind.REAL), "sb/places"),
    Feature(16, "Browser companion", "Oppy's version runs in a web browser. Same data, same rules.", listOf(Kind.SIMULATED), null),
    Feature(17, "Developer controls", "Grant gear, spawn creatures, simulate distance, reset one thing.", listOf(Kind.REAL), "sb/dev"),
)

@Composable
private fun KindTag(k: Kind) {
    Text(
        k.label, color = k.color, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(end = 6.dp),
    )
}

@Composable
fun SafeStopCard(sb: Sandbox) {
    val safe by sb.safe.collectAsStateWithLifecycle()
    Card(colors = CardDefaults.cardColors(containerColor = if (safe) Color(0xFF1F2E26) else Color(0xFF2E2420))) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (safe) "Stopped somewhere safe" else "On the move", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (safe) "Spectacles, the compass, the shop and confrontations are available. Walking 25 m on clears this."
                    else "Stop somewhere safe, off the road, before using the Spectacles or facing a creature.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = safe, onCheckedChange = { sb.confirmSafe(it) })
        }
    }
}

@Composable
fun SandboxHubScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { sb.ensureReady(); sb.refresh() }
    val position by rememberCurrentLocation()
    LaunchedEffect(position) { position?.let { sb.onPosition(it) } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    StoryScaffold("Mechanics Sandbox", nav.back) {
        Text(
            "A playground for every mechanic, with no story and no mystery. Everything can be repeated and reset. Tags say how real each one is on this phone.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        key(version) { WalletLine(sb) }
        SafeStopCard(sb)
        sb.state.pending?.let { p ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2440))) {
                Column(Modifier.padding(12.dp)) {
                    Text("Something surfaced nearby", style = MaterialTheme.typography.titleSmall, color = Palette.Brass)
                    Text(sb.data.title(p.encounterId) + if (p.forced) " (summoned)" else "", style = MaterialTheme.typography.bodyMedium)
                    Row {
                        TextButton(onClick = { nav.go("sb/encounter/${p.encounterId}") }) { Text("Investigate") }
                        TextButton(onClick = { scope.launch { sb.dismissPending() } }) { Text("Leave it") }
                    }
                }
            }
        }
        features.forEach { f ->
            Card(Modifier.fillMaxWidth().clickable {
                if (f.route == null) Toast.makeText(context, "Open Oppy's browser version from the link in the project chat.", Toast.LENGTH_LONG).show()
                else nav.go(f.route.substringBefore('#'))
            }) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${f.n}. ${f.title}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    }
                    Row { f.kinds.forEach { KindTag(it) } }
                    Text(f.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(
            "Real: uses your real walking, camera or sensors. Real camera, simulated AR: drawn over the live camera and pinned by compass, not by surface tracking (true ARCore placement is the next step). Photo-based: prepared photo pairs. Simulated: no real-world counterpart.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun key(v: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(v) { content() }

@Composable
fun WalletLine(sb: Sandbox) {
    val st = sb.state
    val total = st.realMm + st.simMm
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("${sb.sovereigns()} sovereigns", style = MaterialTheme.typography.titleLarge, color = Palette.Brass)
            Text(
                "%.2f miles walked in the sandbox".format(total / 1_609_344.0) +
                    if (st.simMm > 0) " (%.2f of them simulated)".format(st.simMm / 1_609_344.0) else "",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("100 sovereigns a mile, walking or running alike. Fictional money only.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------- exploration, conversations, objects, puzzles

@Composable
fun SandboxExploreScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    val cv by sb.cases.version.collectAsStateWithLifecycle()
    val here by sb.cases.here.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val e = remember(cv) { sb.cases.engine }
    StoryScaffold("Exploration and encounters", nav.back) {
        key(version) {
            val st = sb.state
            Text("Free exploration", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            Text(
                "No case is needed. Every ${sb.data.bucketM} m you walk may surface one anomaly, only if none is waiting, and each rests for ${sb.data.cooldownH} hours after you finish it. The pick is repeatable from the distance.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Next chance in ${((sb.data.bucketM * 1000L - st.bucketMm) / 1000)} m · bucket ${st.bucketIndex}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Exploration on", Modifier.weight(1f))
                Switch(checked = st.exploreOn, onCheckedChange = { on -> scope.launch { sb.act { s.exploreOn = on } } })
            }
            st.pending?.let { p ->
                Button(onClick = { nav.go("sb/encounter/${p.encounterId}") }) { Text("Investigate: ${sb.data.title(p.encounterId)}") }
            }
        }
        if (e == null) { Text("Loading the test pack…"); return@StoryScaffold }
        if (e.state.pendingDialogues.isNotEmpty() || e.state.pendingPuzzles.isNotEmpty()) {
            HorizontalDivider()
            Text("Waiting for you", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            e.state.pendingDialogues.forEach { id ->
                Button(onClick = { nav.go("sb/dialogue/$id") }) { Text("Talk to ${e.characterName(e.case.dialogues[id]?.s("with"))}") }
            }
            e.state.pendingPuzzles.forEach { id -> Button(onClick = { nav.go("sb/puzzle/$id") }) { Text("A puzzle has been offered") } }
        }
        HorizontalDivider()
        Text("Encounters and interactive objects", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
        Text("Open any of them at any time. Ones at a place you are standing at are marked.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        e.case.encounters.forEach { en ->
            val id = en.s("id") ?: return@forEach
            val place = en.s("place") ?: ""
            val n = e.state.completions[id] ?: 0
            val cooling = id in sb.data.spontaneous && SandboxRules(sb.data, sb.state).onCooldown(e.state.lastCompleted[id], System.currentTimeMillis())
            Card(Modifier.fillMaxWidth().clickable { nav.go("sb/encounter/$id") }) {
                Column(Modifier.padding(12.dp)) {
                    Text(sb.data.title(id), style = MaterialTheme.typography.titleSmall)
                    Text(
                        e.placeName(place) + (if (place in here) " · you are here" else "") +
                            (if (n > 0) " · done $n×" else "") + (if (cooling) " · resting" else "") +
                            (if (id in sb.data.spontaneous) " · can surface while exploring" else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider()
        Text("Conversations", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
        Text("Characters remember earlier conversations and how you treated them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        e.case.dialogues.values.forEach { d ->
            val id = d.s("id") ?: return@forEach
            val who = e.characterName(d.s("with"))
            val rel = e.state.relationships[d.s("with")] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Talk to $who")
                    Text("Regard $rel · ${if (id in e.state.dialoguesDone) "spoken before" else "not yet spoken"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        // Talking again keeps the memory (regard and visits); it only reopens the conversation.
                        sb.cases.resetParts { it.dialoguesDone.remove(id); it.pendingDialogues.remove(id) }
                        nav.go("sb/dialogue/$id")
                    }
                }) { Text("Talk") }
            }
        }
        HorizontalDivider()
        Text("Puzzles", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
        e.case.puzzles.values.forEach { p ->
            val id = p.s("id") ?: return@forEach
            val solved = id in e.state.puzzlesSolved
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text((p.s("type") ?: "puzzle").replaceFirstChar { it.uppercase() } + " · " + (p.s("prompt") ?: "").take(48) + "…")
                    if (solved) Text("Solved", style = MaterialTheme.typography.bodySmall, color = Palette.Verdigris)
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        if (solved) sb.cases.resetParts { it.puzzlesSolved.remove(id) }
                        nav.go("sb/puzzle/$id")
                    }
                }) { Text(if (solved) "Again" else "Try") }
            }
        }
        HorizontalDivider()
        Text("Letters received", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
        if (e.state.letters.isEmpty()) Text("None yet. Some objects send one.", style = MaterialTheme.typography.bodySmall)
        e.state.letters.forEach { l ->
            TextButton(onClick = { nav.go("sb/letter/${l.id}") }) {
                Text((e.case.letters[l.id]?.s("subject") ?: l.id) + if (!l.read) " (new)" else "")
            }
        }
    }
}

// ---------------------------------------------------------------- equipment and shop

@Composable
fun SandboxKitScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val position by rememberCurrentLocation()
    var reading by remember { mutableStateOf<Sandbox.Reading?>(null) }
    fun toast(m: String?) { m?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    StoryScaffold("Field kit", nav.back) {
        key(version) {
            WalletLine(sb)
            SafeStopCard(sb)
            val owned = sb.rules.owned()
            sb.data.items.forEach { it0 ->
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(it0.name, style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
                        Text(it0.description, style = MaterialTheme.typography.bodySmall)
                        if (it0.id in owned) {
                            Text("Carried", color = Palette.Verdigris, style = MaterialTheme.typography.labelMedium)
                            if (it0.id == "it.compass") {
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        if (!sb.safe.value) toast("Stop somewhere safe to read the compass.")
                                        else reading = sb.compass(position)
                                    }
                                }) { Text("Read the compass") }
                                reading?.let { r ->
                                    Text(
                                        when {
                                            r.anomaly != null -> "The needle spins: ${r.anomaly} is right beside you."
                                            r.placeName == null -> if (position == null) "Waiting for your position." else "No public sandbox place is tied to a location yet. Use Location Creator."
                                            else -> "${r.placeName}: ${r.distanceM} m, bearing ${r.bearingDeg}° (${compassPoint(r.bearingDeg ?: 0)})"
                                        },
                                        fontStyle = FontStyle.Italic,
                                    )
                                }
                            }
                        } else {
                            Button(onClick = { scope.launch { toast(sb.act { buy(it0.id, sb.caseCurrency()) }) } }) { Text("Buy for ${it0.price} sovereigns") }
                        }
                    }
                }
            }
            Text("The lantern, disruptor, watch and codex are used in confrontations (Creatures).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun compassPoint(deg: Int): String = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[((deg + 22) % 360) / 45]

// ---------------------------------------------------------------- exercise, commitment, rival league

@Composable
fun SandboxLedgerScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val weekMm by produceState(0L, version) { value = sb.weekMm() }
    var km by remember { mutableStateOf("") }
    StoryScaffold("Ledger, commitments and rivals", nav.back) {
        key(version) {
            WalletLine(sb)
            Text("This week: %.2f km".format(weekMm / 1_000_000.0), style = MaterialTheme.typography.titleMedium)
            HorizontalDivider()
            Text("Your weekly commitment", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            Text(
                "Pick your own weekly distance. Meeting it pays ${sb.data.commitmentBonus} sovereigns once that week. Missing it, resting or being ill costs nothing.",
                style = MaterialTheme.typography.bodySmall,
            )
            val c = sb.state.commitmentM
            if (c != null) {
                val pct = (weekMm / (c * 1000.0)).coerceIn(0.0, 1.0)
                Text("%.1f km a week · %d%% so far".format(c / 1000.0, (pct * 100).toInt()) + if (SandboxRules.weekKey(java.time.ZonedDateTime.now()) in sb.state.paidWeeks) " · met" else "")
                androidx.compose.material3.LinearProgressIndicator(progress = { pct.toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(km, { km = it }, label = { Text("km per week") }, modifier = Modifier.weight(1f), singleLine = true)
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val m = km.replace(",", ".").toDoubleOrNull()?.let { (it * 1000).toInt() }
                    scope.launch {
                        val err = if (m == null) "Type a distance in km." else sb.act { setCommitment(m, weekMm, java.time.ZonedDateTime.now()) }
                        err?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                    }
                }) { Text("Set") }
            }
            if (c != null) TextButton(onClick = { scope.launch { sb.act { setCommitment(null, 0, java.time.ZonedDateTime.now()) } } }) { Text("Clear my commitment") }
            HorizontalDivider()
            Text("Rival detectives (simulated)", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            Text(
                "Five fictional rivals. Each covers their weekly distance evenly through the week; nobody is faster, only further. Pass one and they write to you.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Join the league", Modifier.weight(1f))
                Switch(checked = sb.state.leagueOn, onCheckedChange = { on -> scope.launch { sb.act { setLeague(on, weekMm, java.time.ZonedDateTime.now()) } } })
            }
            if (sb.state.leagueOn) {
                val now = java.time.ZonedDateTime.now()
                val r = sb.rules
                val rows = sb.data.rivals.map { it.name to r.rivalWeekMm(it, now) } + ("You" to weekMm)
                rows.sortedByDescending { it.second }.forEachIndexed { i, (name, mm) ->
                    Text("${i + 1}. $name · %.2f km".format(mm / 1_000_000.0), color = if (name == "You") Palette.Brass else MaterialTheme.colorScheme.onSurface)
                }
            }
            if (sb.state.letters.isNotEmpty()) {
                Text("Correspondence", style = MaterialTheme.typography.titleSmall)
                sb.state.letters.reversed().forEach { l ->
                    val rv = sb.data.rivals.firstOrNull { it.id == l.rival }
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2E261C))) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Week of ${l.week} · ${rv?.name ?: l.rival}", style = MaterialTheme.typography.labelMedium, color = Palette.Brass)
                            Text(rv?.quips?.getOrNull(l.quip) ?: "", fontStyle = FontStyle.Italic)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- field journal

@Composable
fun SandboxJournalScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    val cv by sb.cases.version.collectAsStateWithLifecycle()
    val e = remember(cv) { sb.cases.engine }
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf("") }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    StoryScaffold("Field journal", nav.back) {
        key(version + cv) {
            Text("Creatures", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            sb.data.creatures.forEach { c ->
                val known = c.id in sb.state.bestiary
                Text(if (known) "${c.name}: ${c.description} Fears the ${sb.data.spell(c.weakness)?.name}." else "Unknown creature (not yet banished)",
                    color = if (known) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            Text("Evidence and objects", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            if (e == null || e.state.evidence.isEmpty()) Text("Nothing collected yet.", style = MaterialTheme.typography.bodySmall)
            e?.state?.evidence?.forEach { f ->
                val ev = e.case.evidence[f.id]
                Column {
                    Text(ev?.s("name") ?: f.id)
                    ev?.get("description")?.let { Text(e.text(it), style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic) }
                }
            }
            if (e != null && e.state.anomalies.isNotEmpty()) {
                Text("Anomalies noted: ${e.state.anomalies.size}", style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            Text("Your observations", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            OutlinedTextField(note, { note = it }, label = { Text("What did you notice?") }, modifier = Modifier.fillMaxWidth())
            Button(enabled = note.isNotBlank(), onClick = { val t = note; note = ""; scope.launch { sb.addNote(t) } }) { Text("Write it down") }
            sb.state.notes.forEach { n ->
                Column {
                    Text(fmt.format(Date(n.at)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(n.text)
                }
            }
            HorizontalDivider()
            Text("Sandbox log", style = MaterialTheme.typography.titleMedium, color = Palette.Brass)
            sb.state.log.take(25).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

// ---------------------------------------------------------------- developer controls

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SandboxDevScreen(nav: SandboxNav) {
    val sb = rememberSandbox()
    val version by sb.version.collectAsStateWithLifecycle()
    val cv by sb.cases.version.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun toast(m: String?) { m?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    val optics = SandboxOptics.ui
    StoryScaffold("Developer controls", nav.back) {
        key(version + cv) {
            if (sb.state.devSave) Text("This sandbox save has developer changes.", color = Palette.Amber, style = MaterialTheme.typography.bodySmall)
            Section("Equipment") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(onClick = { scope.launch { toast(sb.act { grant("all") }) } }, label = { Text("Grant everything") })
                    sb.data.items.forEach { i -> AssistChip(onClick = { scope.launch { toast(sb.act { grant(i.id) }) } }, label = { Text(i.name) }) }
                }
            }
            Section("Simulate distance (kept apart from real walking)") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(50, 250, 1000, 1609, 5000).forEach { m ->
                        AssistChip(onClick = { scope.launch { sb.simulate(m) } }, label = { Text(if (m == 1609) "+1 mile" else "+$m m") })
                    }
                }
            }
            Section("Spawn an anomaly") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(onClick = { scope.launch { sb.spawnAnomaly(null) } }, label = { Text("Next in line") })
                    sb.data.spontaneous.forEach { id -> AssistChip(onClick = { scope.launch { sb.spawnAnomaly(id) } }, label = { Text(sb.data.title(id)) }) }
                }
            }
            Section("Spawn a creature (starts a confrontation)") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sb.data.creatures.forEach { c ->
                        AssistChip(onClick = {
                            scope.launch {
                                if (!sb.safe.value) sb.confirmSafe(true)
                                val err = sb.act { startFight(c.id, forced = true) }
                                if (err == null) nav.go("sb/creatures") else toast(err)
                            }
                        }, label = { Text(c.name) })
                    }
                }
            }
            Section("Change location (pretend to arrive)") {
                val e = sb.cases.engine
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    e?.world?.places?.values?.forEach { pl ->
                        val id = pl.s("id") ?: return@forEach
                        AssistChip(onClick = { scope.launch { sb.cases.simulateArrival(id); toast("You are now at ${e.placeName(id)}") } }, label = { Text(pl.s("name") ?: id) })
                    }
                }
            }
            Section("Combat balance") {
                val t = sb.rules.tuning()
                Tuning.DEFAULTS.keys.forEach { k ->
                    val lim = Tuning.LIMITS[k]!!
                    var v by remember(k, version) { mutableStateOf((t[k] ?: 0).toFloat()) }
                    Text("${Tuning.LABELS[k]}: ${v.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = v, onValueChange = { v = it }, valueRange = lim.first.toFloat()..lim.second.toFloat(),
                        onValueChangeFinished = { scope.launch { toast(sb.act { setTuning(k, v.toInt()) }) } },
                    )
                }
                TextButton(onClick = { scope.launch { sb.act { setTuning("reset", null) } } }) { Text("Restore default balance") }
            }
            Section("Spectacles presentation (looks only)") {
                Text("Transition", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Optics.transitions.forEach { (id, name) -> FilterChip(selected = optics.transition == id, onClick = { optics.transition = id }, label = { Text(name) }) }
                }
                Text("Transition time: ${optics.durationMs} ms", style = MaterialTheme.typography.bodySmall)
                Slider(optics.durationMs.toFloat(), { optics.durationMs = it.toInt() }, valueRange = 150f..3000f)
                Text("Darkness inside the goggles: ${(optics.darkness * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(optics.darkness, { optics.darkness = it })
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Goggles frame", Modifier.weight(1f)); Switch(optics.goggles, { optics.goggles = it }) }
            }
            Section("Reset one experiment") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "gear" to "Equipment", "combat" to "Combat and bestiary", "commitment" to "Commitment", "league" to "League",
                        "exploration" to "Exploration", "conversations" to "Conversations", "puzzles" to "Puzzles",
                        "objects" to "Objects and letters", "journal" to "Journal notes", "distance" to "Distance and rewards",
                    ).forEach { (k, label) ->
                        AssistChip(onClick = { scope.launch { sb.reset(k); toast("$label reset") } }, label = { Text(label) })
                    }
                }
                var confirm by remember { mutableStateOf(false) }
                if (!confirm) TextButton(onClick = { confirm = true }) { Text("Reset the whole sandbox…") }
                else OutlinedButton(onClick = { confirm = false; scope.launch { sb.reset("all"); toast("Sandbox reset") } }) { Text("Yes, reset the whole sandbox") }
                Text("Resets never touch your real case, your surveyed locations or your real walking history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.Brass)
            content()
        }
    }
}
