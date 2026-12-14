package com.unquietmile.app.ui

import android.graphics.Color as AColor
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/** Downtown Sebastopol, used until we have a GPS fix or any saved places. */
private val SEBASTOPOL = GeoPoint(38.4021, -122.8239)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val repo = rememberRepository()
    val locations by repo.locations.collectAsStateWithLifecycle(initialValue = emptyList())
    val openLocation by rememberUpdatedState(onOpen)

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            controller.setZoom(15.5)
            controller.setCenter(SEBASTOPOL)
        }
    }
    val myLocation = remember {
        MyLocationNewOverlay(GpsMyLocationProvider(context), mapView).apply { enableMyLocation() }
    }
    val centered = remember { booleanArrayOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); myLocation.enableMyLocation() }
                Lifecycle.Event.ON_PAUSE -> { myLocation.disableMyLocation(); mapView.onPause() }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            myLocation.disableMyLocation()
            mapView.onDetach()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Survey map") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                myLocation.myLocation?.let { mapView.controller.animateTo(it) }
            }) { Icon(Icons.Filled.MyLocation, contentDescription = "Center on me") }
        },
    ) { padding ->
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize().padding(padding),
            update = { map ->
                map.overlays.clear()
                locations.forEach { loc ->
                    val lat = loc.latitude ?: return@forEach
                    val lon = loc.longitude ?: return@forEach
                    val point = GeoPoint(lat, lon)
                    val tint = if (loc.isPrivate) AColor.rgb(156, 61, 61) else AColor.rgb(201, 164, 92)
                    map.overlays.add(Polygon(map).apply {
                        points = Polygon.pointsAsCircle(point, loc.arrivalRadiusM.toDouble())
                        fillPaint.color = AColor.argb(50, AColor.red(tint), AColor.green(tint), AColor.blue(tint))
                        outlinePaint.color = tint
                        outlinePaint.strokeWidth = 3f
                        infoWindow = null
                    })
                    map.overlays.add(Marker(map).apply {
                        position = point
                        title = loc.realName.ifBlank { "Untitled" } + if (loc.fictionalName.isNotBlank()) "\n${loc.fictionalName}" else ""
                        snippet = "${loc.category} · tap again to open"
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        setOnMarkerClickListener { m, _ ->
                            if (m.isInfoWindowShown) openLocation(loc.id) else m.showInfoWindow()
                            true
                        }
                    })
                }
                map.overlays.add(myLocation)
                if (!centered[0] && locations.isNotEmpty()) {
                    locations.firstOrNull { it.latitude != null }?.let {
                        map.controller.setCenter(GeoPoint(it.latitude!!, it.longitude!!))
                    }
                    centered[0] = true
                }
                map.invalidate()
            },
        )
    }
}
