package com.unquietmile.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.story.CaseEngine
import com.unquietmile.app.story.CaseManager
import com.unquietmile.app.story.b
import com.unquietmile.app.story.d
import com.unquietmile.app.story.s
import com.unquietmile.app.story.strs
import com.unquietmile.app.story.a
import com.unquietmile.app.story.o
import kotlinx.coroutines.launch

/** Where the routes of the Casebook go. */
class CaseNav(
    val letter: (String) -> Unit,
    val encounter: (String, Boolean) -> Unit,
    val dialogue: (String) -> Unit,
    val puzzle: (String) -> Unit,
    val notebook: () -> Unit,
    val journal: () -> Unit,
    val theory: () -> Unit,
    val places: () -> Unit,
    val lens: (String?) -> Unit,
    val settings: () -> Unit,
)

/** Set by the Mechanics Sandbox so the shared story screens run its separate test engine. */
val LocalCaseManager = androidx.compose.runtime.staticCompositionLocalOf<CaseManager?> { null }

@Composable
fun rememberCases(): CaseManager {
    val context = LocalContext.current
    return LocalCaseManager.current ?: (context.applicationContext as UnquietApp).cases
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CasebookScreen(nav: CaseNav) {
    val cm = rememberCases()
    val version by cm.version.collectAsStateWithLifecycle()
    val here by cm.here.collectAsStateWithLifecycle()
    val position by rememberCurrentLocation()

    LaunchedEffect(Unit) { cm.ensureLoaded(); cm.refresh() }
    LaunchedEffect(position) { position?.let { cm.onPosition(it) } }

    val engine = cm.engine
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(engine?.case?.title ?: "Casebook", maxLines = 1) },
                actions = {
                    IconButton(onClick = { nav.lens(null) }) { Icon(Icons.Filled.CameraAlt, contentDescription = "The Lens") }
                    IconButton(onClick = nav.settings) { Icon(Icons.Filled.Tune, contentDescription = "Story settings") }
                },
            )
        },
    ) { padding ->
        if (version < 0 || engine == null) {
            CaseLibrary(Modifier.padding(padding))
        } else {
            ActiveCase(engine, here, nav, Modifier.padding(padding))
        }
    }
}

@Composable
private fun CaseLibrary(modifier: Modifier) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as UnquietApp }
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val version by cm.version.collectAsStateWithLifecycle()
    val devMode by app.prefs.devMode.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    val covers = remember(version) { cm.covers() }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            status = runCatching {
                context.contentResolver.openInputStream(uri)!!.use { cm.install(it) }
            }.fold({ "Installed ${if (it.kind == "case") "case" else "world pack"}: ${it.title}" }, { "Couldn't install: ${it.message}" })
        }
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(
                "Cases arrive as sealed packages. Installing one shows you only its cover, never what's inside.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (covers.isEmpty()) item { Text("No cases installed yet.") }
        covers.forEach { cover ->
            item {
                val id = cover.s("id") ?: return@item
                val worldOk = cm.hasWorld(cover.s("world"))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(cover.s("title") ?: id, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        cover.s("blurb")?.let { Text(it, fontStyle = FontStyle.Italic) }
                        Text(
                            listOfNotNull(
                                cover.d("estimatedMiles")?.let { "About ${it.toInt()} miles" },
                                cover.d("estimatedDays")?.let { "${it.toInt()} days" },
                                cover.a("contentNotes").strs().takeIf { it.isNotEmpty() }?.joinToString(", "),
                                if (cover.b("testCase")) "Test case" else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!worldOk) Text("Needs its world pack (${cover.s("world")}). Install that first.", color = MaterialTheme.colorScheme.error)
                        Button(enabled = worldOk, onClick = { scope.launch { cm.startCase(id) } }) { Text("Open the case") }
                    }
                }
            }
        }
        item {
            OutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Install a case or world pack…")
            }
        }
        if (devMode) item {
            OutlinedButton(onClick = { scope.launch { cm.installTestPackages(); status = "Installed the test world and test case." } }, modifier = Modifier.fillMaxWidth()) {
                Text("Install the test case (developer)")
            }
        }
        status?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
        if (!devMode) item {
            Text(
                "To try the built-in test case, turn on Developer mode in Settings (gear icon on the Expedition tab).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActiveCase(e: CaseEngine, here: Set<String>, nav: CaseNav, modifier: Modifier) {
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val st = e.state

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "Day ${e.caseDay} · %.1f miles walked on this case".format(e.caseM / 1609.344) +
                    (e.case.chapters.lastOrNull { it.s("id") in st.chapters }?.s("title")?.let { " · $it" } ?: ""),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (e.closed) {
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Case closed", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        Text("Your notebook and correspondence remain below.")
                        OutlinedButton(onClick = { scope.launch { cm.closeCaseView() } }) { Text("Return to the case library") }
                    }
                }
            }
        }

        // Happening here and now
        val nowItems = here.flatMap { p -> e.encountersAt(p).map { p to it } }
        if (nowItems.isNotEmpty()) {
            section("Here, now")
            nowItems.forEach { (place, en) ->
                item {
                    val lensy = en.o("presentation")?.s("type") in setOf("arObject", "apparition")
                    ActionRow(Icons.Filled.Explore, "Something at ${e.placeName(place)}", if (lensy) "Raise the Lens" else "Investigate") {
                        val id = en.s("id") ?: return@ActionRow
                        if (lensy) nav.lens(id) else nav.encounter(id, false)
                    }
                }
            }
        }

        if (st.pendingDialogues.isNotEmpty() || st.pendingPuzzles.isNotEmpty()) {
            section("Waiting for you")
            st.pendingDialogues.toList().forEach { id ->
                item { ActionRow(Icons.Filled.Forum, "A conversation with ${e.characterName(e.case.dialogues[id]?.s("with"))}", "Talk") { nav.dialogue(id) } }
            }
            st.pendingPuzzles.toList().forEach { id ->
                item { ActionRow(Icons.Filled.Extension, "A puzzle", "Attempt") { nav.puzzle(id) } }
            }
        }

        if (st.conclusionOpen && !e.closed) {
            item {
                Button(onClick = nav.theory, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Gavel, null); Spacer(Modifier.width(8.dp)); Text("Present your theory")
                }
            }
        }

        if (st.reveals.isNotEmpty()) {
            section("Places of interest")
            st.reveals.values.sortedBy { it.at }.forEach { r ->
                item {
                    val done = e.case.encounters.filter { it.s("place") == r.place }.all { it.s("id") in st.encounters }
                    val method = when (r.method) {
                        "marker" -> "Marked on your map"
                        "searchArea" -> "Somewhere within ${r.searchRadiusM ?: 100} m"
                        "compass" -> "A bearing only"
                        "photo" -> "A photograph"
                        "riddle" -> "A riddle"
                        else -> r.method
                    }
                    ActionRow(Icons.Filled.Place, if (r.method == "marker" || done) e.placeName(r.place) else "An unnamed place", method + if (done) " · investigated" else "") { nav.places() }
                }
            }
        }

        val remote = e.remoteOptions()
        if (remote.isNotEmpty()) {
            section("Can't get there?")
            remote.forEach { en ->
                item {
                    ActionRow(Icons.Filled.Mail, "Ask the archive about ${e.placeName(en.s("place") ?: "")}", "Request") {
                        nav.encounter(en.s("id") ?: return@ActionRow, true)
                    }
                }
            }
        }

        section("Correspondence")
        if (st.letters.isEmpty()) item { Text("No letters yet. Walk, and they will come.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        st.letters.reversed().forEach { r ->
            item {
                val l = e.case.letters[r.id]
                ActionRow(Icons.Filled.Mail, l?.s("subject") ?: "A letter", "From ${e.characterName(l?.s("from"))}", unread = !r.read) { nav.letter(r.id) }
            }
        }

        section("Records")
        item { ActionRow(Icons.Filled.MenuBook, "Notebook", "${st.evidence.size} evidence · ${st.claims.size} claims · ${st.proven.size} facts") { nav.notebook() } }
        item { ActionRow(Icons.Filled.RecordVoiceOver, "Journal", "${st.journal.size} entries heard") { nav.journal() } }
        item { ActionRow(Icons.Filled.Place, "Places and arrivals", "Where the town's places are on your survey") { nav.places() } }
    }
}

private fun LazyListScope.section(title: String) {
    item { Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
}

@Composable
fun ActionRow(icon: ImageVector, title: String, subtitle: String, unread: Boolean = false, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (unread) Icon(Icons.Filled.Circle, "Unread", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(10.dp))
        }
    }
}
