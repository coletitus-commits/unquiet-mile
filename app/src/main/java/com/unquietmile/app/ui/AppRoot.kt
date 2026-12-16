package com.unquietmile.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.SurveyRepository
import com.unquietmile.app.sensors.LocationTracker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

@Composable
fun rememberRepository(): SurveyRepository {
    val context = LocalContext.current
    return remember { (context.applicationContext as UnquietApp).repository }
}

fun Context.hasPermission(p: String) =
    ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

/** Live GPS position while the screen is visible, or null before the first fix. */
@Composable
fun rememberCurrentLocation(): State<Location?> {
    val context = LocalContext.current
    val flow: Flow<Location?> = remember {
        LocationTracker(context).fixes(2000).map<Location, Location?> { it }.catch { }
    }
    return flow.collectAsStateWithLifecycle(initialValue = null)
}

private val corePermissions = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

@Composable
fun AppRoot() {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(context.hasPermission(Manifest.permission.CAMERA) && context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION))
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = context.hasPermission(Manifest.permission.CAMERA) && context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    if (!granted) {
        PermissionScreen { launcher.launch(corePermissions) }
        return
    }

    val nav = rememberNavController()
    val caseNav = remember(nav) {
        CaseNav(
            letter = { nav.navigate("case/letter/$it") },
            encounter = { id, remote -> nav.navigate("case/encounter/$id?remote=$remote") },
            dialogue = { nav.navigate("case/dialogue/$it") },
            puzzle = { nav.navigate("case/puzzle/$it") },
            notebook = { nav.navigate("case/notebook") },
            journal = { nav.navigate("case/journal") },
            theory = { nav.navigate("case/theory") },
            places = { nav.navigate("case/places") },
            lens = { id -> nav.navigate(if (id == null) "lens" else "lens?encounter=$id") },
            settings = { nav.navigate("case/settings") },
        )
    }
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(navController = nav, startDestination = "field") {
        // The live AR camera is the main game screen; everything else is one tap away.
        composable("field") {
            com.unquietmile.app.field.ui.FieldScreen(
                onHome = { nav.navigate("home") { launchSingleTop = true } },
                onMap = { nav.navigate("sb/map") },
                onJournal = { nav.navigate("sb/journal") },
            )
        }
        composable("home") {
            HomeScreen(
                onSettings = { nav.navigate("settings") },
                casebook = { CasebookScreen(caseNav) },
                survey = {
                    LocationListScreen(
                        onNew = { nav.navigate("capture") },
                        onOpen = { nav.navigate("edit/$it") },
                        onMap = { nav.navigate("map") },
                        onExport = { nav.navigate("export") },
                    )
                },
                workshop = {
                    WorkshopScreen(
                        onSandbox = { nav.navigate("sb") },
                        onLens = { nav.navigate("lab/lens") },
                        onAr = { nav.navigate("lab/ar") },
                        onArtwork = { nav.navigate("lab/artwork") },
                        onAudio = { nav.navigate("lab/audio") },
                        onBackup = { nav.navigate("lab/backup") },
                    )
                },
            )
        }
        composable("settings") { SettingsScreen(onBack = back) }
        // ---- Mechanics Sandbox: a separate test engine, never the real case.
        val sbNav = com.unquietmile.app.ui.sandbox.SandboxNav(go = { nav.navigate(it) }, back = back)
        fun sbRoute(route: String, content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit) =
            composable(route) { entry -> com.unquietmile.app.ui.sandbox.SandboxScope { content(entry) } }
        sbRoute("sb") { com.unquietmile.app.ui.sandbox.SandboxHubScreen(sbNav) }
        sbRoute("sb/explore") { com.unquietmile.app.ui.sandbox.SandboxExploreScreen(sbNav) }
        sbRoute("sb/spectacles") { com.unquietmile.app.ui.sandbox.SandboxSpectaclesScreen(sbNav) }
        sbRoute("sb/transform") { com.unquietmile.app.ui.sandbox.SandboxTransformScreen(sbNav) }
        sbRoute("sb/creatures") { com.unquietmile.app.ui.sandbox.SandboxCreaturesScreen(sbNav) }
        sbRoute("sb/kit") { com.unquietmile.app.ui.sandbox.SandboxKitScreen(sbNav) }
        sbRoute("sb/ledger") { com.unquietmile.app.ui.sandbox.SandboxLedgerScreen(sbNav) }
        sbRoute("sb/journal") { com.unquietmile.app.ui.sandbox.SandboxJournalScreen(sbNav) }
        sbRoute("sb/map") { com.unquietmile.app.ui.sandbox.SandboxMapScreen(sbNav) }
        sbRoute("sb/dev") { com.unquietmile.app.ui.sandbox.SandboxDevScreen(sbNav) }
        sbRoute("sb/places") { CasePlacesScreen(back) }
        sbRoute("sb/encounter/{id}") { EncounterScreen(it.arguments?.getString("id") ?: "", remote = false, onBack = back, onLens = { nav.navigate("sb/spectacles") }) }
        sbRoute("sb/dialogue/{id}") { DialogueScreen(it.arguments?.getString("id") ?: "", back) }
        sbRoute("sb/puzzle/{id}") { PuzzleScreen(it.arguments?.getString("id") ?: "", back) }
        sbRoute("sb/letter/{id}") { LetterScreen(it.arguments?.getString("id") ?: "", back) }
        composable("lab/lens") { LabLensScreen(back) }
        composable(
            "lab/ar?locationId={locationId}",
            arguments = listOf(navArgument("locationId") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) {
            ArLabScreen(it.arguments?.getString("locationId"), back) { loc, x ->
                nav.navigate("lab/ar/run/$x" + (loc?.let { l -> "?locationId=$l" } ?: ""))
            }
        }
        composable(
            "lab/ar/run/{experiment}?locationId={locationId}",
            arguments = listOf(navArgument("locationId") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { ArExperimentScreen(it.arguments?.getString("locationId"), it.arguments?.getString("experiment") ?: "", back) }
        composable("lab/artwork") { ArtworkListScreen(back) { id -> nav.navigate("lab/artwork/$id") } }
        composable("lab/artwork/{id}") { entry ->
            val id = entry.arguments?.getString("id") ?: return@composable
            ArtworkViewerScreen(
                id, back,
                onAlign = { photoId -> nav.navigate("capture?locationId=$id&ghost=$photoId") },
                onLive = { nav.navigate("lab/ar/run/${com.unquietmile.app.lab.ArExperiments.TRANSITION}?locationId=$id") },
            )
        }
        composable("lab/audio") { AudioBenchScreen(back) }
        composable("lab/backup") { BackupScreen(back) }
        composable("case/letter/{id}") { LetterScreen(it.arguments?.getString("id") ?: "", back) }
        composable(
            "case/encounter/{id}?remote={remote}",
            arguments = listOf(navArgument("remote") { type = NavType.BoolType; defaultValue = false }),
        ) {
            EncounterScreen(
                id = it.arguments?.getString("id") ?: "",
                remote = it.arguments?.getBoolean("remote") ?: false,
                onBack = back,
                onLens = { id -> nav.navigate("lens?encounter=$id") },
            )
        }
        composable("case/dialogue/{id}") { DialogueScreen(it.arguments?.getString("id") ?: "", back) }
        composable("case/puzzle/{id}") { PuzzleScreen(it.arguments?.getString("id") ?: "", back) }
        composable("case/notebook") { NotebookScreen(back) }
        composable("case/journal") { JournalScreen(back) }
        composable("case/theory") { TheoryScreen(back) }
        composable("case/places") { CasePlacesScreen(back) }
        composable("case/settings") { StorySettingsScreen(back) }
        composable(
            "lens?encounter={encounter}",
            arguments = listOf(navArgument("encounter") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { LensScreen(it.arguments?.getString("encounter"), back) }
        composable(
            "capture?locationId={locationId}&ghost={ghost}",
            arguments = listOf(
                navArgument("locationId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("ghost") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            val existing = entry.arguments?.getString("locationId")
            CaptureScreen(
                ghostPhotoId = entry.arguments?.getString("ghost"),
                existingLocationId = existing,
                onFinished = { id ->
                    if (existing != null || id == null) {
                        nav.popBackStack()
                    } else {
                        nav.navigate("edit/$id") { popUpTo("home") }
                    }
                },
            )
        }
        composable("edit/{id}") { entry ->
            val id = entry.arguments?.getString("id") ?: return@composable
            EditLocationScreen(
                locationId = id,
                onBack = { nav.popBackStack() },
                onAddPhotos = { nav.navigate("capture?locationId=$id") },
                onOpenPhoto = { nav.navigate("photo/$it") },
                onArtwork = { nav.navigate("lab/artwork/$id") },
                onArLab = { nav.navigate("lab/ar?locationId=$id") },
                onAlign = { photoId -> nav.navigate("capture?locationId=$id&ghost=$photoId") },
            )
        }
        composable("photo/{id}") { entry ->
            val id = entry.arguments?.getString("id") ?: return@composable
            PhotoScreen(photoId = id, onBack = { nav.popBackStack() })
        }
        composable("map") {
            MapScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate("edit/$it") })
        }
        composable("export") {
            ExportScreen(onBack = { nav.popBackStack() })
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("The Unquiet Mile", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text("Location Creator", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(24.dp))
            Text(
                "To survey places around town, the app needs your precise location (to record where you are standing) " +
                    "and the camera (to photograph each place). Nothing leaves your phone unless you export it.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRequest) { Text("Allow location and camera") }
            Spacer(Modifier.height(12.dp))
            Text(
                "When Android asks, choose \"Precise\" and \"While using the app\". If you said no earlier, open " +
                    "Settings > Apps > Unquiet Mile > Permissions.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
