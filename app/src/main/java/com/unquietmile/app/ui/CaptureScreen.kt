package com.unquietmile.app.ui

import android.hardware.SensorManager
import android.location.Location
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.unquietmile.app.data.SurveyPhoto
import com.unquietmile.app.media.ImageUtils
import com.unquietmile.app.sensors.LocationTracker
import com.unquietmile.app.sensors.OrientationReading
import com.unquietmile.app.sensors.OrientationTracker
import com.unquietmile.app.sensors.PositionAverager
import com.unquietmile.app.sensors.PositionFix
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Camera + live GPS/compass readout. With no [existingLocationId], the first photo (or "Pin without photo")
 * registers a new location at the averaged GPS position. Otherwise photos are added to that location.
 */
@Composable
fun CaptureScreen(existingLocationId: String?, onFinished: (String?) -> Unit, ghostPhotoId: String? = null) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val repo = rememberRepository()
    val scope = rememberCoroutineScope()

    var locationId by rememberSaveable { mutableStateOf(existingLocationId) }
    val averager = remember { PositionAverager() }
    val orientationTracker = remember { OrientationTracker(context) }
    var live by remember { mutableStateOf<Location?>(null) }
    var averaged by remember { mutableStateOf<PositionFix?>(null) }
    var orientation by remember { mutableStateOf<OrientationReading?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var shotsThisSession by remember { mutableIntStateOf(0) }
    val flash = remember { Animatable(0f) }

    val existing by remember(existingLocationId) {
        existingLocationId?.let { repo.location(it) } ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val photos by remember(locationId) {
        locationId?.let { repo.photos(it) } ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                LocationTracker(context).fixes(1000).collect { l ->
                    live = l
                    averager.add(l)
                    averaged = averager.estimate()
                    orientationTracker.updateDeclination(l)
                }
            } catch (e: SecurityException) {
                message = "Location permission is off."
            }
        }
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            orientationTracker.readings().collect { orientation = it }
        }
    }

    // Camera
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (e: Exception) {
                message = "Camera unavailable: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
    // The screen is locked to portrait, so tell the camera how the phone is really held.
    DisposableEffect(Unit) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(o: Int) {
                if (o == OrientationEventListener.ORIENTATION_UNKNOWN) return
                imageCapture.targetRotation = when (o) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
        listener.enable()
        onDispose { listener.disable() }
    }

    fun ensureLocation(after: (String) -> Unit) {
        val id = locationId
        if (id != null) { after(id); return }
        scope.launch {
            val newId = repo.createLocation(averaged, orientation)
            locationId = newId
            after(newId)
        }
    }

    fun shoot() {
        if (busy) return
        busy = true
        val shotOrientation = orientation
        val shotLocation = live
        ensureLocation { id ->
            val photoId = UUID.randomUUID().toString()
            val rel = repo.photoPath(photoId)
            val file = repo.prepareMediaFile(rel)
            val metadata = ImageCapture.Metadata().apply { location = shotLocation }
            val options = ImageCapture.OutputFileOptions.Builder(file).setMetadata(metadata).build()
            imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch {
                        ImageUtils.writeHeading(file, shotOrientation)
                        repo.addPhoto(
                            SurveyPhoto(
                                id = photoId,
                                locationId = id,
                                fileName = rel,
                                takenAt = System.currentTimeMillis(),
                                latitude = shotLocation?.latitude,
                                longitude = shotLocation?.longitude,
                                accuracyM = shotLocation?.takeIf { it.hasAccuracy() }?.accuracy,
                                headingDeg = shotOrientation?.cameraHeadingDeg,
                                elevationDeg = shotOrientation?.cameraElevationDeg,
                                rollDeg = shotOrientation?.rollDeg,
                            )
                        )
                        shotsThisSession++
                        busy = false
                        flash.snapTo(0.8f)
                        flash.animateTo(0f, tween(350))
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    busy = false
                    message = "Photo failed: ${exception.message}"
                }
            })
        }
    }

    fun finish() {
        if (locationId == null && existingLocationId == null) {
            ensureLocation { onFinished(it) }
        } else {
            onFinished(locationId)
        }
    }

    BackHandler { onFinished(locationId) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (ghostPhotoId != null) {
            val ghost by remember(ghostPhotoId) { repo.photo(ghostPhotoId) }.collectAsStateWithLifecycle(initialValue = null)
            ghost?.let { g -> AlignmentGuide(repo.mediaFile(g.fileName), g, orientation, live) }
        }
        Box(Modifier.fillMaxSize().alpha(flash.value).background(Color.White))

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            // Top readout
            Column(
                Modifier.fillMaxWidth().padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onFinished(locationId) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (existingLocationId != null) "Adding photos to ${existing?.realName ?: "location"}"
                        else if (locationId != null) "Location registered. Keep shooting."
                        else "New location",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    AccuracyBadge(averaged?.accuracyM)
                }
                Spacer(Modifier.height(6.dp))
                val a = averaged
                Text(
                    if (a != null) "${Fmt.coord(a.latitude)}, ${Fmt.coord(a.longitude)}  (${a.samples} fixes averaged)"
                    else "Waiting for GPS… step outside and away from tall buildings.",
                    color = Color.White, fontSize = 13.sp,
                )
                val o = orientation
                Text(
                    if (o != null) "Camera facing ${Fmt.heading(o.cameraHeadingDeg)}${if (o.isMagneticNorth) " (magnetic)" else ""} · tilt ${o.cameraElevationDeg.roundToInt()}°"
                    else "Compass unavailable",
                    color = Color.White, fontSize = 13.sp,
                )
                if (o != null && o.accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW) {
                    Text("Compass needs calibrating: wave the phone in a figure 8.", color = Palette.Amber, fontSize = 13.sp)
                }
                val ex = existing
                if (ex != null && live != null && ex.latitude != null) {
                    val d = distanceTo(live!!, ex)
                    Text("${Fmt.distance(d)} from the saved point", color = Color.White, fontSize = 13.sp)
                }
                if (locationId == null && (a?.accuracyM ?: 99f) > 15f) {
                    Text("Tip: stand still for 10–20 seconds for better accuracy.", color = Palette.Amber, fontSize = 13.sp)
                }
                message?.let { Text(it, color = Palette.Rust, fontSize = 13.sp) }
            }

            Spacer(Modifier.weight(1f))

            // Bottom controls
            Row(
                Modifier.fillMaxWidth().padding(bottom = 24.dp, start = 20.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${photos.size}",
                        color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    )
                    Text("photos here", color = Color.White, fontSize = 12.sp)
                }
                Box(
                    Modifier.size(78.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(8.dp)
                        .background(if (busy) Color.Gray else Palette.Brass, CircleShape)
                        .clickable(enabled = !busy) { shoot() },
                )
                Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (locationId == null) {
                        OutlinedButton(onClick = { finish() }) { Text("Pin only", color = Color.White) }
                    } else {
                        Button(onClick = { finish() }) {
                            Icon(Icons.Filled.Check, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccuracyBadge(accuracyM: Float?) {
    Text(
        Fmt.accuracy(accuracyM),
        color = Color.Black,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        modifier = Modifier
            .background(Fmt.accuracyColor(accuracyM), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
