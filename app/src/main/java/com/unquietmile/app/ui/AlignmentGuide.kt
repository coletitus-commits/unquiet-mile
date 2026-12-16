package com.unquietmile.app.ui

import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.unquietmile.app.data.SurveyPhoto
import com.unquietmile.app.lab.Anchors
import com.unquietmile.app.sensors.OrientationReading
import com.unquietmile.app.sensors.OrientationTracker
import kotlin.math.abs
import kotlin.math.roundToInt

/** Turn the differences between "now" and the original photo into plain instructions. */
object AlignmentAdvice {
    data class Line(val text: String, val ok: Boolean)

    fun lines(photo: SurveyPhoto, o: OrientationReading?, here: Location?): List<Line> {
        val out = mutableListOf<Line>()
        if (here != null && photo.latitude != null && photo.longitude != null) {
            val r = FloatArray(2)
            Location.distanceBetween(here.latitude, here.longitude, photo.latitude, photo.longitude, r)
            val ok = r[0] <= maxOf(3f, here.accuracy * 0.5f)
            out += Line(if (ok) "Standing in the right spot" else "Move ${Fmt.distance(r[0])} ${OrientationTracker.cardinal(r[1])}", ok)
        }
        if (o != null) {
            photo.headingDeg?.let { h ->
                val d = Anchors.angleDiff(h, o.cameraHeadingDeg)
                out += Line(if (abs(d) <= 3) "Facing matches" else "Turn ${if (d > 0) "right" else "left"} ${abs(d).roundToInt()}°", abs(d) <= 3)
            }
            photo.elevationDeg?.let { e ->
                val d = e - o.cameraElevationDeg
                out += Line(if (abs(d) <= 3) "Tilt matches" else "Tilt ${if (d > 0) "up" else "down"} ${abs(d).roundToInt()}°", abs(d) <= 3)
            }
            photo.rollDeg?.let { r ->
                val d = Anchors.angleDiff(r, o.rollDeg)
                out += Line(if (abs(d) <= 4) "Level matches" else "Rotate ${if (d > 0) "clockwise" else "anticlockwise"} ${abs(d).roundToInt()}°", abs(d) <= 4)
            }
        }
        return out
    }
}

/** A see-through copy of an earlier photo over the live camera, with turn/tilt/move advice. */
@Composable
fun AlignmentGuide(photoFile: Any, photo: SurveyPhoto, o: OrientationReading?, here: Location?, modifier: Modifier = Modifier) {
    var ghost by remember { mutableFloatStateOf(0.4f) }
    Box(modifier.fillMaxSize()) {
        AsyncImage(
            model = photoFile, contentDescription = "Original photo",
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(ghost),
        )
        val lines = AlignmentAdvice.lines(photo, o, here)
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp, start = 16.dp, end = 16.dp).fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).padding(10.dp),
        ) {
            val allOk = lines.isNotEmpty() && lines.all { it.ok }
            Text(if (allOk) "Aligned. Take the shot." else "Line up with the original", color = if (allOk) Palette.Verdigris else Palette.Brass, fontSize = 15.sp)
            lines.forEach { l -> Text((if (l.ok) "✓ " else "• ") + l.text, color = if (l.ok) Palette.Verdigris else Color.White, fontSize = 13.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ghost", color = Color.White, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                Slider(value = ghost, onValueChange = { ghost = it }, valueRange = 0f..0.9f, modifier = Modifier.weight(1f))
            }
        }
    }
}
