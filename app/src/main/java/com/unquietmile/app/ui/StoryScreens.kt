package com.unquietmile.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.SurveyLocation
import com.unquietmile.app.story.CaseEngine
import com.unquietmile.app.story.a
import com.unquietmile.app.story.b
import com.unquietmile.app.story.d
import com.unquietmile.app.story.i
import com.unquietmile.app.story.o
import com.unquietmile.app.story.objs
import com.unquietmile.app.story.s
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

// ---------------------------------------------------------------- shared pieces

/** The active engine, re-read whenever the story changes. */
@Composable
fun rememberEngine(): CaseEngine? {
    val cm = rememberCases()
    val version by cm.version.collectAsStateWithLifecycle()
    return remember(version) { cm.engine }
}

/** Leaves a screen whose subject no longer exists (for example after a case was reset). */
@Composable
fun BackOut(onBack: () -> Unit) {
    LaunchedEffect(Unit) { onBack() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun StoryText(text: String, italic: Boolean = false) {
    Text(text, fontFamily = FontFamily.Serif, style = MaterialTheme.typography.bodyLarge, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal)
}

@Composable
fun SpokenLine(e: CaseEngine, lineId: String?) {
    lineId ?: return
    val line = e.case.lines[lineId] ?: return
    val cm = rememberCases()
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(e.characterName(line.s("speaker")), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            StoryText(e.text(line["text"]))
        }
        IconButton(onClick = { cm.speakLine(e, lineId) }) { Icon(Icons.Filled.VolumeUp, contentDescription = "Listen") }
    }
}

@Composable
fun CaseImage(e: CaseEngine, asset: String?, modifier: Modifier = Modifier) {
    asset ?: return
    val cm = rememberCases()
    val file = remember(asset) { cm.assetFile(e, asset) } ?: return
    AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)))
}

// ---------------------------------------------------------------- letters

@Composable
fun LetterScreen(id: String, onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val l = e.case.letters[id] ?: return BackOut(onBack)
    LaunchedEffect(id) { cm.act { eng -> eng.state.letters.firstOrNull { it.id == id }?.read = true } }
    StoryScaffold(l.s("subject") ?: "Letter", onBack) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2E261C))) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("From ${e.characterName(l.s("from"))}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                StoryText(e.text(l["body"]))
                CaseImage(e, e.asset(l["image"]))
            }
        }
        OutlinedButton(onClick = {
            val audio = e.asset(l["audio"])?.let { cm.assetFile(e, it) }
            val voice = (e.case.characters[l.s("from")] ?: e.world.characters[l.s("from")])?.o("voice")
            cm.speakText(e.text(l["body"]), audio, voice?.d("ttsPitch")?.toFloat() ?: 1f, voice?.d("ttsRate")?.toFloat() ?: 1f)
        }) { Text("Read it aloud") }
    }
}

// ---------------------------------------------------------------- encounters (non-AR)

@Composable
fun EncounterScreen(id: String, remote: Boolean, onBack: () -> Unit, onLens: (String) -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val en = e.case.encountersById[id] ?: return BackOut(onBack)
    val repeatable = (en["once"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "false"
    val done = id in e.state.encounters && !repeatable
    var finished by remember { mutableStateOf(done) }

    StoryScaffold(e.placeName(en.s("place") ?: ""), onBack) {
        if (remote) {
            StoryText("You write to the archive. A reply comes by the next post.", italic = true)
            if (!finished) {
                Button(onClick = { scope.launch { cm.act { it.completeEncounter(id, remote = true) }; finished = true } }) { Text("Open the reply") }
            } else {
                SpokenLine(e, en.o("remote")?.s("line"))
                Text("Anything it contained is now in your notebook.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@StoryScaffold
        }
        val pres = en.o("presentation")
        val usable = if (pres?.s("type") in setOf("arObject", "apparition")) en.o("fallback") ?: pres else pres
        if (pres?.s("type") in setOf("arObject", "apparition") && !finished) {
            Button(onClick = { onLens(id) }, modifier = Modifier.fillMaxWidth()) { Text("Raise the Lens") }
            Text("Or examine it without the camera:", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (usable != null) Presentation(e, id, usable, onComplete = {
            if (!finished) scope.launch { cm.act { it.completeEncounter(id, remote = false) }; finished = true }
        })
        if (finished) {
            HorizontalDivider()
            Text("Recorded in your notebook.", color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Renders scene, preparedScene, compare, letter or audio presentations. */
@Composable
fun Presentation(e: CaseEngine, encounterId: String, p: JsonObject, onComplete: () -> Unit) {
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    when (p.s("type")) {
        "compare" -> {
            var split by remember { mutableFloatStateOf(0.5f) }
            val before = e.asset(p["image"])?.let { cm.assetFile(e, it) }
            val after = e.asset(p["imageAfter"])?.let { cm.assetFile(e, it) }
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(8.dp))) {
                AsyncImage(model = before, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                AsyncImage(
                    model = after, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().drawWithContent {
                        clipRect(left = size.width * split) { this@drawWithContent.drawContent() }
                    },
                )
            }
            Slider(value = split, onValueChange = { split = it })
            SpokenLine(e, p.s("line"))
            Button(onClick = onComplete) { Text("Note what has changed") }
        }
        "letter" -> {
            p.s("letter")?.let { lid -> e.case.letters[lid]?.let { StoryText(e.text(it["body"])) } }
            SpokenLine(e, p.s("line"))
            Button(onClick = onComplete) { Text("Keep it") }
        }
        "audio" -> {
            SpokenLine(e, p.s("line"))
            LaunchedEffect(encounterId) { p.s("line")?.let { cm.speakLine(e, it) } }
            Button(onClick = onComplete) { Text("Continue") }
        }
        else -> { // scene, preparedScene
            val hotspots = p.a("hotspots").objs()
            val img = e.asset(p["image"])?.let { cm.assetFile(e, it) }
            val tapped = remember { mutableStateListOf<Int>() }
            val optics = com.unquietmile.app.ui.sandbox.LocalOptics.current
            val toastCtx = androidx.compose.ui.platform.LocalContext.current
            if (optics != null) com.unquietmile.app.ui.sandbox.SpectaclesBar(com.unquietmile.app.ui.sandbox.rememberSandbox()) { msg ->
                android.widget.Toast.makeText(toastCtx, msg, android.widget.Toast.LENGTH_LONG).show()
            }
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
                if (optics == null) {
                    AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    // Mechanics Sandbox: the Veil's darker counterpart, revealed with the chosen transition.
                    val veilImg = e.asset(p["veilImage"])?.let { cm.assetFile(e, it) }
                    val lensId by com.unquietmile.app.ui.sandbox.rememberSandbox().lens.collectAsStateWithLifecycle()
                    val progress = com.unquietmile.app.ui.sandbox.veilProgress(com.unquietmile.app.ui.sandbox.rememberSandbox(), optics)
                    com.unquietmile.app.ui.sandbox.VeilStack(progress, optics.transition, Modifier.fillMaxSize(),
                        ordinary = { AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) },
                        veil = {
                            AsyncImage(
                                model = veilImg ?: img, contentDescription = null, contentScale = ContentScale.Crop,
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(com.unquietmile.app.ui.sandbox.Optics.matrix(lensId)),
                                modifier = Modifier.fillMaxSize(),
                            )
                        },
                    )
                    if (optics.goggles) com.unquietmile.app.ui.sandbox.GogglesFrame(progress, optics.darkness)
                }
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    hotspots.forEachIndexed { i, h ->
                        if (h["when"] != null && !e.cond(h["when"])) return@forEachIndexed
                        val w = (h.d("w") ?: 0.15).toFloat(); val hh = (h.d("h") ?: 0.15).toFloat()
                        val x = (h.d("x") ?: 0.5).toFloat() - w / 2; val y = (h.d("y") ?: 0.5).toFloat() - hh / 2
                        val pulse = Pulse(h.s("animation"))
                        Box(
                            Modifier.offset(maxWidth * x, maxHeight * y).size(maxWidth * w, maxHeight * hh)
                                .border(2.dp, Palette.Brass.copy(alpha = if (i in tapped) 0.2f else pulse), RoundedCornerShape(50))
                                .clickable {
                                    if (i !in tapped) tapped += i
                                    scope.launch { cm.act { it.tapHotspot(encounterId, i, h) } }
                                },
                        )
                    }
                }
            }
            if (hotspots.isNotEmpty()) Text("Tap what draws your eye.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            SpokenLine(e, p.s("line"))
            Button(onClick = onComplete, enabled = hotspots.isEmpty() || tapped.isNotEmpty()) { Text("Take it as evidence") }
        }
    }
}

@Composable
private fun Pulse(animation: String?): Float {
    if (animation == null || animation == "none") return 0.9f
    val t by produceState(0f) { while (true) { value = (System.currentTimeMillis() % 1600L) / 1600f; kotlinx.coroutines.delay(50) } }
    val wave = kotlin.math.sin(t * 2 * Math.PI).toFloat()
    return when (animation) {
        "flicker" -> if ((t * 10).toInt() % 3 == 0) 0.2f else 0.9f
        else -> 0.55f + 0.4f * wave
    }
}

// ---------------------------------------------------------------- dialogue

@Composable
fun DialogueScreen(id: String, onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val d = e.case.dialogues[id] ?: return BackOut(onBack)
    var nodeId by remember { mutableStateOf(d.s("start")) }
    val transcript = remember { mutableStateListOf<String>() }
    var over by remember { mutableStateOf(id in e.state.dialoguesDone) }

    LaunchedEffect(nodeId) {
        val n = nodeId?.let { e.dialogueNode(id, it) } ?: return@LaunchedEffect
        cm.act { it.enterNode(n) }
        n.s("line")?.let { cm.speakLine(e, it) }
        if (n.s("next") == null && n.a("choices").isEmpty()) { over = true; cm.act { it.finishDialogue(id) } }
    }

    StoryScaffold("Conversation with ${e.characterName(d.s("with"))}", onBack) {
        transcript.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontStyle = FontStyle.Italic) }
        val node = nodeId?.let { e.dialogueNode(id, it) }
        if (node != null) {
            SpokenLine(e, node.s("line"))
            val choices = e.choices(node)
            if (choices.isNotEmpty() && !over) {
                choices.forEach { ch ->
                    OutlinedButton(onClick = {
                        transcript += "“" + (ch.s("text") ?: "") + "”"
                        scope.launch {
                            cm.act { it.apply(ch["effects"]) }
                            val next = ch.s("next")
                            if (next == null) { over = true; cm.act { it.finishDialogue(id) } } else nodeId = next
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(ch.s("text") ?: "…") }
                }
            } else if (node.s("next") != null && !over) {
                Button(onClick = { nodeId = node.s("next") }) { Text("Go on") }
            }
        }
        if (over) {
            Button(onClick = onBack) { Text("Take your leave") }
        } else {
            TextButton(onClick = { scope.launch { cm.act { it.skipDialogue(id) }; onBack() } }) { Text("Skip, and hear a summary instead") }
        }
    }
}

// ---------------------------------------------------------------- puzzle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PuzzleScreen(id: String, onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val p = e.case.puzzles[id] ?: return BackOut(onBack)
    var answer by remember { mutableStateOf("") }
    var hintsShown by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val order = remember { mutableStateListOf<Int>() }
    val solved = id in e.state.puzzlesSolved
    val options = p.a("options").let { arr -> arr.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } }

    StoryScaffold("A puzzle", onBack) {
        StoryText(e.text(p["prompt"]))
        CaseImage(e, p.s("image"))
        if (solved) {
            Text("Solved.", color = MaterialTheme.colorScheme.primary)
            Button(onClick = onBack) { Text("Back to the casebook") }
            return@StoryScaffold
        }
        when (p.s("type")) {
            "choice" -> options.forEachIndexed { i, o ->
                OutlinedButton(onClick = { answer = i.toString() }, modifier = Modifier.fillMaxWidth()) {
                    Text((if (answer == i.toString()) "▶ " else "") + o)
                }
            }
            "order" -> {
                Text("Tap the items in order.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEachIndexed { i, o ->
                        FilterChip(selected = i in order, onClick = { if (i in order) order.remove(i) else order.add(i) }, label = {
                            Text((if (i in order) "${order.indexOf(i) + 1}. " else "") + o)
                        })
                    }
                }
            }
            else -> OutlinedTextField(value = answer, onValueChange = { answer = it }, label = { Text("Your answer") }, modifier = Modifier.fillMaxWidth())
        }
        Button(onClick = {
            scope.launch {
                var ok = false
                val given = if (p.s("type") == "order") order.joinToString(",") else answer
                cm.act { ok = it.tryPuzzle(id, given) }
                message = if (ok) "Correct." else "That isn't it."
            }
        }) { Text("Submit") }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        val hints = p.a("hints").mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        hints.take(hintsShown).forEachIndexed { i, h -> Text("Hint ${i + 1}: $h", fontStyle = FontStyle.Italic) }
        Row {
            if (hintsShown < hints.size) TextButton(onClick = { hintsShown++ }) { Text("A hint, please") }
            TextButton(onClick = { scope.launch { cm.act { it.giveUpPuzzle(id) }; onBack() } }) { Text("Let the narrator work it out") }
        }
    }
}

// ---------------------------------------------------------------- notebook and journal

@Composable
fun NotebookScreen(onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    val st = e.state
    val detective = e.env.mode == "detective"
    StoryScaffold("Notebook", onBack) {
        TabRow(selectedTabIndex = tab) {
            listOf("Evidence", "Claims", "Facts", "Theory", "Oddities").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) })
            }
        }
        when (tab) {
            0 -> {
                if (st.evidence.isEmpty()) Text("Nothing yet.")
                st.evidence.forEach { f ->
                    val ev = e.case.evidence[f.id] ?: return@forEach
                    Card {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(ev.s("name") ?: "Evidence", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            CaseImage(e, e.asset(ev["image"]))
                            StoryText(e.text(ev["description"]))
                            if (detective && ev["examine"] != null) StoryText(e.text(ev["examine"]), italic = true)
                            ev.a("interpretations").objs().filter { it["when"] == null || e.cond(it["when"]) }.forEach { ip ->
                                SpokenLine(e, ip.s("line"))
                            }
                        }
                    }
                }
            }
            1 -> {
                if (st.claims.isEmpty()) Text("No one has told you anything yet.")
                st.claims.forEach { c ->
                    Text("${e.characterName(c.by)} says:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    StoryText("“" + e.text(e.case.statements[c.statement]?.get("text")) + "”")
                    TextButton(onClick = { scope.launch { cm.act { it.state.hypotheses += c.statement } } }) { Text("Pin to theory board") }
                }
                val rivalBacks = e.case.rivals.flatMap { r -> r.a("stages").objs().filter { it.s("id") in st.rivalStages }.lastOrNull()?.let { listOf(r to it) } ?: emptyList() }
                rivalBacks.forEach { (r, stage) ->
                    HorizontalDivider()
                    Text("${e.characterName(r.s("character"))} currently believes:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    stage.a("backs").forEach { b -> StoryText("“" + e.text(e.case.statements[(b as? kotlinx.serialization.json.JsonPrimitive)?.content]?.get("text")) + "”", italic = true) }
                }
            }
            2 -> {
                if (st.proven.isEmpty()) Text("Nothing is established yet.")
                st.proven.forEach { id -> StoryText("• " + e.text(e.case.statements[id]?.get("text"))) }
            }
            3 -> {
                Text("Pin claims or facts here as you form a theory.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                st.hypotheses.toList().forEach { id ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { StoryText("• " + e.text(e.case.statements[id]?.get("text"))) }
                        TextButton(onClick = { scope.launch { cm.act { it.state.hypotheses -= id } } }) { Text("Unpin") }
                    }
                }
                st.proven.filter { it !in st.hypotheses }.forEach { id ->
                    TextButton(onClick = { scope.launch { cm.act { it.state.hypotheses += id } } }) { Text("Pin fact: " + e.text(e.case.statements[id]?.get("text")).take(60)) }
                }
            }
            else -> {
                if (st.anomalies.isEmpty()) Text("Nothing out of place. Yet.")
                st.anomalies.forEach { id -> StoryText("• " + e.text(e.case.statements[id]?.get("text")), italic = true) }
            }
        }
    }
}

@Composable
fun JournalScreen(onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    StoryScaffold("Journal", onBack) {
        if (e.state.journal.isEmpty()) Text("Nothing heard yet.")
        e.state.journal.asReversed().distinctBy { it.id }.forEach { h ->
            Text(Fmt.date(h.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SpokenLine(e, h.id)
        }
    }
}

// ---------------------------------------------------------------- the final theory

@Composable
fun TheoryScreen(onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val c = e.case.conclusion ?: return BackOut(onBack)
    val chosen = remember { mutableStateMapOf<String, String>() }
    val cited = remember { mutableStateListOf<String>() }
    var message by remember { mutableStateOf<String?>(null) }
    val minimum = c.i("minimumCitations") ?: 0

    StoryScaffold("Your theory", onBack) {
        if (e.closed) {
            Text("The case is closed.", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            SpokenLine(e, c.s("epilogue"))
            return@StoryScaffold
        }
        SpokenLine(e, c.s("intro"))
        c.a("questions").objs().forEach { q ->
            val qid = q.s("id") ?: return@forEach
            Text(q.s("prompt") ?: "", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            e.visibleAnswers(q).forEach { ans ->
                val aid = ans.s("id") ?: return@forEach
                OutlinedButton(onClick = { chosen[qid] = aid }, modifier = Modifier.fillMaxWidth()) {
                    Text((if (chosen[qid] == aid) "▶ " else "") + (ans.s("text") ?: ""))
                }
            }
        }
        HorizontalDivider()
        Text("Cite your evidence (at least $minimum)", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        e.state.evidence.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = f.id in cited, onCheckedChange = { if (it) cited += f.id else cited -= f.id })
                Text(e.case.evidence[f.id]?.s("name") ?: f.id)
            }
        }
        Button(
            enabled = chosen.size == c.a("questions").size && cited.size >= minimum,
            onClick = {
                scope.launch {
                    var result: String? = null
                    cm.act { result = it.submitTheory(chosen.toMap(), cited.toList()) }
                    message = if (result == null) "Your theory needs more support." else null
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Present it") }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("You can't take it back once presented.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- places and bindings

@Composable
fun CasePlacesScreen(onBack: () -> Unit) {
    val e = rememberEngine() ?: return BackOut(onBack)
    val cm = rememberCases()
    val context = LocalContext.current
    val app = remember { context.applicationContext as UnquietApp }
    val scope = rememberCoroutineScope()
    val devMode by app.prefs.devMode.collectAsStateWithLifecycle()
    val locations by app.repository.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    val version by cm.version.collectAsStateWithLifecycle()
    val bound by produceState<Map<String, SurveyLocation>>(emptyMap(), version) { value = cm.placeLocations() }
    var picking by remember { mutableStateOf<String?>(null) }

    StoryScaffold("Places", onBack) {
        Text(
            "Each place in ${e.world.townName} stands on one of your surveyed locations. Arrive within its radius and the town takes notice.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        e.world.places.values.filter { it.s("id") != null }.forEach { pl ->
            val pid = pl.s("id")!!
            val revealed = e.state.reveals[pid]
            val visible = revealed != null || pl.s("locationId") == null || devMode
            if (!visible) return@forEach
            val loc = bound[pid]
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(pl.s("name") ?: pid, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    val stateImg = e.placeState(pid)?.let { e.asset(it["victorianImage"]) } ?: pl.s("victorianImage")
                    CaseImage(e, stateImg)
                    revealed?.let { r ->
                        r.hint?.let { StoryText(e.text(it), italic = true) }
                        r.image?.let { CaseImage(e, it) }
                    }
                    pl.s("viewingNote")?.let { Text("Stand: $it", style = MaterialTheme.typography.bodySmall) }
                    if (pl.b("daylightOnly")) Text("Daylight only.", style = MaterialTheme.typography.bodySmall)
                    val visits = e.state.visits[pid]?.count ?: 0
                    Text(
                        (if (loc != null) "On your survey: ${loc.realName}" else "Not yet tied to a surveyed location") + " · visited $visits time${if (visits == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (pl.s("locationId") == null) {
                        OutlinedButton(onClick = { picking = pid }) { Text(if (loc == null) "Choose its location" else "Change location") }
                    }
                    if (devMode) {
                        TextButton(onClick = { scope.launch { cm.simulateArrival(pid) } }) { Text("Simulate arriving here (developer)") }
                    }
                }
            }
        }
    }

    picking?.let { pid ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("Which surveyed place is this?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    locations.filter { !it.isPrivate || e.world.places[pid]?.b("private") == true }.forEach { l ->
                        TextButton(onClick = { scope.launch { cm.bind(pid, l.id) }; picking = null }) {
                            Text(l.realName.ifBlank { "Untitled" } + if (l.fictionalName.isNotBlank()) " (${l.fictionalName})" else "")
                        }
                    }
                    if (locations.isEmpty()) Text("Survey some places in the Survey tab first.")
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { cm.bind(pid, null) }; picking = null }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- story settings

@Composable
fun StorySettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as UnquietApp }
    val cm = rememberCases()
    val scope = rememberCoroutineScope()
    val name by app.prefs.investigatorName.collectAsStateWithLifecycle()
    val address by app.prefs.investigatorAddress.collectAsStateWithLifecycle()
    val mode by app.prefs.playMode.collectAsStateWithLifecycle()
    val intensity by app.prefs.intensity.collectAsStateWithLifecycle()
    val narration by app.prefs.narration.collectAsStateWithLifecycle()
    var confirmAbandon by remember { mutableStateOf(false) }

    StoryScaffold("Your investigator", onBack) {
        OutlinedTextField(value = name, onValueChange = { app.prefs.setInvestigatorName(it) }, label = { Text("Your investigator's name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = address, onValueChange = { app.prefs.setInvestigatorAddress(it) }, label = { Text("How letters address you (e.g. Detective, Mx., or blank)") }, modifier = Modifier.fillMaxWidth())

        Text("How to play", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == "expedition", onClick = { app.prefs.setPlayMode("expedition") }, label = { Text("Expedition") })
            FilterChip(selected = mode == "detective", onClick = { app.prefs.setPlayMode("detective") }, label = { Text("Detective") })
        }
        Text(
            if (mode == "expedition") "The story comes to you as you walk. Conversations and puzzles resolve themselves, and you hear a summary."
            else "You hold the conversations and solve the puzzles yourself.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("Intensity", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("gentle", "standard", "intense").forEach { lvl ->
                FilterChip(selected = intensity == lvl, onClick = { app.prefs.setIntensity(lvl) }, label = { Text(lvl.replaceFirstChar { it.uppercase() }) })
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Read lines aloud")
                Text("Uses recorded audio when a case includes it, otherwise the phone's voice.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = narration, onCheckedChange = { app.prefs.setNarration(it); if (!it) cm.stopSpeaking() })
        }

        if (cm.engine != null) {
            HorizontalDivider()
            OutlinedButton(onClick = { scope.launch { cm.closeCaseView() } }) { Text("Set this case aside (keeps progress)") }
            TextButton(onClick = { confirmAbandon = true }) { Text("Abandon and reset this case", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmAbandon) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmAbandon = false },
            title = { Text("Reset this case?") },
            text = { Text("All progress in it will be erased.") },
            confirmButton = { TextButton(onClick = { confirmAbandon = false; scope.launch { cm.abandonCase() } }) { Text("Reset", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmAbandon = false }) { Text("Cancel") } },
        )
    }
}
