package com.unquietmile.app.lens

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.withFrameMillis
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin
import kotlin.random.Random

/** A back-camera preview bound to the screen's lifecycle. */
@Composable
fun rememberCameraPreview(): PreviewView {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            // TextureView mode, so a colour filter can be applied to the whole layer.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            runCatching {
                val p = future.get(); provider = p
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
    return previewView
}

/** The camera with the Lens treatment applied. [compare] shows the untouched camera. */
@Composable
fun LensCameraLayer(previewView: PreviewView, settings: LensSettings, compare: Boolean = false, modifier: Modifier = Modifier) {
    LaunchedEffect(settings, compare) {
        val density = previewView.resources.displayMetrics.density
        if (compare || settings.isPlain) {
            EngravingShader.apply(previewView, null, 0f, density)
            previewView.setLayerType(View.LAYER_TYPE_NONE, null)
        } else if (settings.engraving > 0f && EngravingShader.apply(previewView, ColorMatrixColorFilter(LensLooks.matrix(settings)), settings.engraving, density)) {
            // Engraving (with the colour look chained underneath) is on.
        } else {
            EngravingShader.apply(previewView, null, 0f, density)
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(LensLooks.matrix(settings)) }
            previewView.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        }
    }
    Box(modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (!compare) LensOverlays(settings)
    }
}

/** Grain, vignette, fog and gaslight flicker drawn over whatever is underneath. */
@Composable
fun LensOverlays(s: LensSettings, modifier: Modifier = Modifier) {
    if (s.grain <= 0f && s.vignette <= 0f && s.fog <= 0f && s.flicker <= 0f) return
    val t by produceState(0L) { val start = withFrameMillis { it }; while (true) { value = withFrameMillis { it } - start } }
    Canvas(modifier.fillMaxSize()) {
        val sec = t / 1000f
        if (s.fog > 0f) {
            // Slow banks of fog drifting sideways, heavier toward the ground.
            val bank = Random(7)
            repeat(9) { i ->
                val speed = 0.015f + bank.nextFloat() * 0.03f
                val baseX = bank.nextFloat()
                val y = size.height * (0.35f + bank.nextFloat() * 0.65f)
                val r = size.width * (0.45f + bank.nextFloat() * 0.5f)
                val x = (((baseX + sec * speed * (if (i % 2 == 0) 1 else -1)) % 1f + 1f) % 1f) * (size.width + 2 * r) - r
                val a = s.fog * (0.22f + 0.12f * sin(sec * 0.3f + i))
                drawCircle(
                    Brush.radialGradient(listOf(Color(0xFFD8D8D2).copy(alpha = a.coerceIn(0f, 1f)), Color.Transparent), Offset(x, y), r),
                    radius = r, center = Offset(x, y),
                )
            }
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFCFCFC8).copy(alpha = 0.35f * s.fog)), startY = size.height * 0.45f))
        }
        if (s.flicker > 0f) {
            val f = (sin(sec * 7.3f) + sin(sec * 13.1f + 1.3f) * 0.6f + sin(sec * 2.1f) * 0.4f) / 2f
            drawRect(Color.Black.copy(alpha = (0.06f + 0.08f * f).coerceIn(0f, 0.3f) * s.flicker * 2f))
            drawRect(Brush.radialGradient(listOf(Color(0xFFFFB347).copy(alpha = 0.10f * s.flicker), Color.Transparent), center, size.maxDimension * 0.7f))
        }
        if (s.grain > 0f) {
            val rnd = Random((t / 70).toInt())
            repeat((500 * s.grain).toInt()) {
                val x = rnd.nextFloat() * size.width
                val y = rnd.nextFloat() * size.height
                val light = rnd.nextBoolean()
                drawCircle((if (light) Color.White else Color.Black).copy(alpha = rnd.nextFloat() * 0.16f * s.grain + 0.02f), radius = 1.3f, center = Offset(x, y))
            }
        }
        if (s.vignette > 0f) {
            drawRect(
                Brush.radialGradient(
                    0f to Color.Transparent, (0.85f - 0.35f * s.vignette) to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f * s.vignette),
                    center = center, radius = size.maxDimension * 0.72f,
                )
            )
        }
    }
}

object LensSnapshot {
    /** Saves the current preview, with colour, vignette and grain, to Pictures/Unquiet Mile. Returns the file name. */
    suspend fun save(context: Context, previewView: PreviewView, s: LensSettings): String? {
        val src = previewView.bitmap ?: return null
        return withContext(Dispatchers.IO) {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val c = AndroidCanvas(out)
            c.drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(LensLooks.matrix(s)) })
            if (s.fog > 0f) {
                c.drawColor(android.graphics.Color.argb((60 * s.fog).toInt(), 215, 215, 210))
            }
            if (s.grain > 0f) {
                val rnd = Random(1); val p = Paint()
                repeat((src.width * src.height / 400 * s.grain).toInt()) {
                    p.color = if (rnd.nextBoolean()) android.graphics.Color.WHITE else android.graphics.Color.BLACK
                    p.alpha = (rnd.nextFloat() * 40 * s.grain).toInt()
                    c.drawPoint(rnd.nextFloat() * src.width, rnd.nextFloat() * src.height, p)
                }
            }
            if (s.vignette > 0f) {
                val r = maxOf(src.width, src.height) * 0.72f
                val p = Paint().apply {
                    shader = RadialGradient(
                        src.width / 2f, src.height / 2f, r,
                        intArrayOf(0, 0, android.graphics.Color.argb((230 * s.vignette).toInt(), 0, 0, 0)),
                        floatArrayOf(0f, 0.85f - 0.35f * s.vignette, 1f), Shader.TileMode.CLAMP,
                    )
                }
                c.drawRect(0f, 0f, src.width.toFloat(), src.height.toFloat(), p)
            }
            val name = "Lens_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Unquiet Mile")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
            context.contentResolver.openOutputStream(uri)?.use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            name
        }
    }
}
