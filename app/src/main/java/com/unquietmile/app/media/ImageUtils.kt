package com.unquietmile.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.unquietmile.app.sensors.OrientationReading
import java.io.File
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageUtils {

    /** Decodes a photo scaled to fit [maxDim], rotated upright according to its EXIF data. */
    fun loadUpright(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val rotation = runCatching { ExifInterface(file).rotationDegrees }.getOrDefault(0)
        val scale = min(1f, maxDim / max(bmp.width, bmp.height).toFloat())
        if (rotation == 0 && scale >= 1f) return bmp
        val m = Matrix().apply {
            postScale(scale, scale)
            postRotate(rotation.toFloat())
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    /** Writes a smaller upright JPEG copy (used to keep exports small enough to upload). */
    fun writeResized(file: File, maxDim: Int, out: OutputStream): Boolean {
        val bmp = loadUpright(file, maxDim) ?: return false
        return bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
    }

    /** Adds the compass heading to the photo's EXIF so other apps can see which way it faced. */
    fun writeHeading(file: File, orientation: OrientationReading?) {
        orientation ?: return
        runCatching {
            val exif = ExifInterface(file)
            exif.setAttribute(
                ExifInterface.TAG_GPS_IMG_DIRECTION,
                "${(orientation.cameraHeadingDeg * 100).roundToInt()}/100",
            )
            exif.setAttribute(
                ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
                if (orientation.isMagneticNorth) "M" else "T",
            )
            exif.saveAttributes()
        }
    }
}
