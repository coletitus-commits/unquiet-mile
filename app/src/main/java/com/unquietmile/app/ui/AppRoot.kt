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
    NavHost(navController = nav, startDestination = "list") {
        composable("list") {
            LocationListScreen(
                onNew = { nav.navigate("capture") },
                onOpen = { nav.navigate("edit/$it") },
                onMap = { nav.navigate("map") },
                onExport = { nav.navigate("export") },
            )
        }
        composable(
            "capture?locationId={locationId}",
            arguments = listOf(navArgument("locationId") { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { entry ->
            val existing = entry.arguments?.getString("locationId")
            CaptureScreen(
                existingLocationId = existing,
                onFinished = { id ->
                    if (existing != null || id == null) {
                        nav.popBackStack()
                    } else {
                        nav.navigate("edit/$id") { popUpTo("list") }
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
