package com.unquietmile.app.field.ar

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.unquietmile.app.field.Kind
import kotlin.math.cos
import kotlin.math.sin

/**
 * Placeholder art, drawn in code so the prototype needs no asset files. Each one is a flat
 * picture shown on a card in the scene. Real artwork (or 3D models) can replace these later
 * without touching the rules.
 */
object Sprites {
    fun draw(kind: Kind): Bitmap = when (kind) {
        Kind.GHOST -> ghost()
        Kind.DOORWAY -> doorway()
        Kind.GARGOYLE -> gargoyle()
        Kind.SYMBOL -> symbol()
        Kind.EYES -> eyes()
        Kind.MOTH -> moth()
        Kind.WISP -> glow(Color.argb(255, 235, 255, 250), Color.argb(200, 120, 230, 220))
        Kind.ARTIFACT -> glow(Color.argb(200, 255, 230, 170), Color.argb(110, 120, 220, 210))
    }

    private fun canvas(w: Int, h: Int): Pair<Bitmap, Canvas> {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return b to Canvas(b)
    }

    private fun paint(color: Int, blur: Float = 0f, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        if (blur > 0f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        if (stroke > 0f) { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    }

    private fun ghost(): Bitmap {
        val (b, c) = canvas(256, 512)
        val body = Path().apply {
            moveTo(78f, 118f)
            cubicTo(52f, 220f, 40f, 340f, 34f, 468f)
            val xs = listOf(34f, 66f, 98f, 128f, 160f, 192f, 222f)
            for (i in 1 until xs.size) {
                val midX = (xs[i - 1] + xs[i]) / 2f
                quadTo(midX, if (i % 2 == 0) 445f else 505f, xs[i], 470f)
            }
            cubicTo(216f, 340f, 204f, 220f, 178f, 118f)
            arcTo(RectF(66f, 44f, 190f, 176f), 0f, -180f, false)
            close()
        }
        c.drawPath(body, paint(Color.argb(140, 170, 230, 240), blur = 22f))
        c.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 40f, 0f, 510f, Color.argb(235, 232, 242, 248), Color.argb(10, 180, 220, 235), Shader.TileMode.CLAMP)
        })
        // Folds of the shroud.
        val fold = paint(Color.argb(60, 90, 120, 140), stroke = 5f)
        c.drawLine(110f, 190f, 96f, 430f, fold)
        c.drawLine(150f, 195f, 168f, 420f, fold)
        val hollow = paint(Color.argb(230, 20, 28, 36))
        c.drawOval(RectF(96f, 92f, 118f, 124f), hollow)
        c.drawOval(RectF(138f, 92f, 160f, 124f), hollow)
        c.drawOval(RectF(119f, 140f, 137f, 168f), paint(Color.argb(170, 20, 28, 36)))
        return b
    }

    private fun doorway(): Bitmap {
        val w = 512; val h = 906
        val (b, c) = canvas(w, h)
        val cx = 256f; val cy = 0.44f * h
        val irx = 0.29f * w; val iry = 0.29f * h
        val orx = irx + 64f; val ory = iry + 70f
        val inner = Path().apply {
            arcTo(RectF(cx - irx, cy - iry, cx + irx, cy + iry), 180f, 180f, true)
            lineTo(cx + irx, 0.965f * h); lineTo(cx - irx, 0.965f * h); close()
        }
        val outer = Path().apply {
            arcTo(RectF(cx - orx, cy - ory, cx + orx, cy + ory), 180f, 180f, true)
            lineTo(cx + orx, h.toFloat()); lineTo(cx - orx, h.toFloat()); close()
        }
        val frame = Path(outer).apply { op(inner, Path.Op.DIFFERENCE) }
        c.drawPath(frame, paint(Color.argb(120, 0, 0, 0), blur = 18f))
        c.drawPath(frame, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(128, 122, 112), Color.rgb(66, 62, 58), Shader.TileMode.CLAMP)
        })
        // Voussoirs round the arch and courses down the sides.
        val joint = paint(Color.argb(170, 36, 32, 30), stroke = 4f)
        for (i in 0..12) {
            val a = Math.toRadians(180.0 + i * 15.0)
            c.drawLine(cx + irx * cos(a).toFloat(), cy + iry * sin(a).toFloat(), cx + orx * cos(a).toFloat(), cy + ory * sin(a).toFloat(), joint)
        }
        var y = cy + 60f
        while (y < h) {
            c.drawLine(cx - orx, y, cx - irx, y, joint); c.drawLine(cx + irx, y, cx + orx, y, joint); y += 72f
        }
        c.drawPath(inner, paint(Color.argb(200, 30, 26, 24), stroke = 6f))
        c.drawPath(outer, paint(Color.argb(200, 30, 26, 24), stroke = 6f))
        // Keystone with a carved mark.
        val ks = Path().apply { moveTo(cx - 26f, cy - ory - 4f); lineTo(cx + 26f, cy - ory - 4f); lineTo(cx + 16f, cy - iry + 6f); lineTo(cx - 16f, cy - iry + 6f); close() }
        c.drawPath(ks, paint(Color.rgb(140, 134, 122)))
        c.drawPath(ks, joint)
        c.drawCircle(cx, cy - iry - 30f, 9f, paint(Color.argb(220, 120, 230, 210), stroke = 3f))
        // Moss.
        val moss = paint(Color.argb(150, 70, 110, 60))
        val r = java.util.Random(4)
        repeat(60) {
            val a = Math.toRadians(180.0 + r.nextDouble() * 180.0)
            val t = 0.3f + r.nextFloat() * 0.7f
            val px = cx + (irx + (orx - irx) * t) * cos(a).toFloat()
            val py = cy + (iry + (ory - iry) * t) * sin(a).toFloat()
            c.drawCircle(px, py, 2f + r.nextFloat() * 5f, moss)
        }
        return b
    }

    private fun gargoyle(): Bitmap {
        val (b, c) = canvas(512, 625)
        val stone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(230f, 300f, 330f, Color.rgb(150, 146, 138), Color.rgb(64, 62, 60), Shader.TileMode.CLAMP)
        }
        val line = paint(Color.argb(200, 30, 28, 26), stroke = 5f)
        // Wings, spread behind.
        for (side in listOf(-1f, 1f)) {
            val wing = Path().apply {
                moveTo(256f + side * 60f, 300f)
                lineTo(256f + side * 150f, 120f)
                lineTo(256f + side * 236f, 70f)
                quadTo(256f + side * 220f, 190f, 256f + side * 200f, 240f)
                quadTo(256f + side * 170f, 230f, 256f + side * 160f, 280f)
                quadTo(256f + side * 130f, 270f, 256f + side * 120f, 330f)
                quadTo(256f + side * 95f, 320f, 256f + side * 80f, 380f)
                close()
            }
            c.drawPath(wing, paint(Color.argb(110, 0, 0, 0), blur = 14f))
            c.drawPath(wing, stone)
            c.drawPath(wing, line)
            c.drawLine(256f + side * 150f, 120f, 256f + side * 160f, 280f, line)
            c.drawLine(256f + side * 150f, 120f, 256f + side * 200f, 240f, line)
        }
        // Plinth.
        c.drawRect(96f, 520f, 416f, 625f, paint(Color.rgb(72, 68, 64)))
        c.drawRect(96f, 520f, 416f, 625f, line)
        c.drawLine(96f, 548f, 416f, 548f, line)
        // Crouched body, haunches, forelegs.
        c.drawOval(RectF(146f, 290f, 366f, 520f), stone); c.drawOval(RectF(146f, 290f, 366f, 520f), line)
        c.drawOval(RectF(120f, 400f, 220f, 525f), stone); c.drawOval(RectF(120f, 400f, 220f, 525f), line)
        c.drawOval(RectF(292f, 400f, 392f, 525f), stone); c.drawOval(RectF(292f, 400f, 392f, 525f), line)
        c.drawRoundRect(RectF(206f, 380f, 238f, 520f), 14f, 14f, stone); c.drawRoundRect(RectF(206f, 380f, 238f, 520f), 14f, 14f, line)
        c.drawRoundRect(RectF(274f, 380f, 306f, 520f), 14f, 14f, stone); c.drawRoundRect(RectF(274f, 380f, 306f, 520f), 14f, 14f, line)
        for (x in listOf(206f, 216f, 226f, 274f, 284f, 294f)) c.drawLine(x + 6f, 512f, x + 4f, 524f, line)
        // Head, horns, ears, jaw.
        for (side in listOf(-1f, 1f)) {
            val horn = Path().apply { moveTo(256f + side * 30f, 210f); quadTo(256f + side * 70f, 160f, 256f + side * 58f, 120f); lineTo(256f + side * 50f, 205f); close() }
            c.drawPath(horn, stone); c.drawPath(horn, line)
            val ear = Path().apply { moveTo(256f + side * 55f, 235f); lineTo(256f + side * 100f, 205f); lineTo(256f + side * 62f, 262f); close() }
            c.drawPath(ear, stone); c.drawPath(ear, line)
        }
        c.drawOval(RectF(192f, 196f, 320f, 320f), stone); c.drawOval(RectF(192f, 196f, 320f, 320f), line)
        c.drawOval(RectF(214f, 268f, 298f, 322f), stone); c.drawOval(RectF(214f, 268f, 298f, 322f), line)
        val fang = paint(Color.rgb(200, 196, 180))
        c.drawPath(Path().apply { moveTo(232f, 292f); lineTo(240f, 312f); lineTo(246f, 292f); close() }, fang)
        c.drawPath(Path().apply { moveTo(266f, 292f); lineTo(272f, 312f); lineTo(280f, 292f); close() }, fang)
        c.drawLine(216f, 238f, 246f, 252f, line); c.drawLine(296f, 238f, 266f, 252f, line)
        // Eyes: painted pure red-orange so the shader can light them.
        val eye = paint(Color.rgb(235, 60, 18))
        c.drawCircle(234f, 258f, 9f, eye); c.drawCircle(278f, 258f, 9f, eye)
        // Weathering.
        val r = java.util.Random(9)
        val pit = paint(Color.argb(70, 20, 20, 20))
        repeat(140) { c.drawCircle(130f + r.nextFloat() * 250f, 200f + r.nextFloat() * 320f, 1f + r.nextFloat() * 2.5f, pit) }
        return b
    }

    private fun symbol(): Bitmap {
        val (b, c) = canvas(512, 512)
        val cx = 256f; val cy = 256f
        val glowP = paint(Color.argb(150, 255, 150, 50), blur = 14f, stroke = 20f)
        val lineP = paint(Color.argb(255, 255, 214, 130), stroke = 7f)
        val thin = paint(Color.argb(255, 255, 200, 110), stroke = 4f)
        fun both(block: (Paint) -> Unit) { block(glowP); block(lineP) }
        both { c.drawCircle(cx, cy, 228f, it) }
        c.drawCircle(cx, cy, 198f, thin)
        for (i in 0 until 36) {
            val a = Math.toRadians(i * 10.0)
            val l = if (i % 3 == 0) 22f else 10f
            c.drawLine(cx + (198f + 4f) * cos(a).toFloat(), cy + (198f + 4f) * sin(a).toFloat(),
                cx + (198f + 4f + l) * cos(a).toFloat(), cy + (198f + 4f + l) * sin(a).toFloat(), thin)
        }
        // Seven-pointed star.
        val pts = (0 until 7).map { i ->
            val a = Math.toRadians(-90.0 + i * 360.0 / 7.0)
            (cx + 190f * cos(a).toFloat()) to (cy + 190f * sin(a).toFloat())
        }
        val star = Path().apply {
            moveTo(pts[0].first, pts[0].second)
            for (k in 1..7) { val p = pts[(k * 3) % 7]; lineTo(p.first, p.second) }
            close()
        }
        both { c.drawPath(star, it) }
        both { c.drawCircle(cx, cy, 74f, it) }
        // An eye at the centre.
        val eyeShape = Path().apply {
            moveTo(cx - 56f, cy); quadTo(cx, cy - 46f, cx + 56f, cy); quadTo(cx, cy + 46f, cx - 56f, cy); close()
        }
        both { c.drawPath(eyeShape, it) }
        c.drawCircle(cx, cy, 14f, paint(Color.argb(255, 255, 230, 160)))
        // Glyph marks at each point.
        for ((x, y) in pts) {
            val dx = (x - cx) / 190f; val dy = (y - cy) / 190f
            val gx = cx + dx * 140f; val gy = cy + dy * 140f
            c.drawLine(gx - 9f, gy - 9f, gx + 9f, gy + 9f, thin)
            c.drawLine(gx, gy - 12f, gx, gy + 12f, thin)
        }
        return b
    }

    private fun eyes(): Bitmap {
        val (b, c) = canvas(512, 256)
        for (x in listOf(170f, 342f)) {
            c.drawCircle(x, 128f, 70f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(x, 128f, 70f, Color.argb(160, 200, 255, 120), Color.argb(0, 120, 200, 60), Shader.TileMode.CLAMP)
            })
            val almond = Path().apply { moveTo(x - 46f, 128f); quadTo(x, 88f, x + 46f, 128f); quadTo(x, 168f, x - 46f, 128f); close() }
            c.drawPath(almond, paint(Color.rgb(226, 250, 150)))
            c.drawOval(RectF(x - 7f, 98f, x + 7f, 158f), paint(Color.rgb(16, 20, 8)))
        }
        return b
    }

    private fun moth(): Bitmap {
        val (b, c) = canvas(256, 256)
        c.drawCircle(128f, 128f, 110f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(128f, 128f, 110f, Color.argb(90, 255, 250, 220), Color.argb(0, 255, 250, 220), Shader.TileMode.CLAMP)
        })
        val wing = paint(Color.argb(235, 236, 228, 205))
        val edge = paint(Color.argb(200, 120, 110, 90), stroke = 3f)
        for (side in listOf(-1f, 1f)) {
            val up = Path().apply { moveTo(128f, 120f); cubicTo(128f + side * 40f, 40f, 128f + side * 120f, 50f, 128f + side * 112f, 110f); quadTo(128f + side * 70f, 140f, 128f, 132f); close() }
            val low = Path().apply { moveTo(128f, 134f); cubicTo(128f + side * 60f, 140f, 128f + side * 96f, 200f, 128f + side * 56f, 210f); quadTo(128f + side * 20f, 190f, 128f, 150f); close() }
            c.drawPath(up, wing); c.drawPath(up, edge); c.drawPath(low, wing); c.drawPath(low, edge)
            c.drawCircle(128f + side * 74f, 98f, 13f, paint(Color.argb(220, 90, 80, 60)))
            c.drawCircle(128f + side * 74f, 98f, 5f, paint(Color.argb(255, 240, 230, 200)))
            c.drawLine(128f, 104f, 128f + side * 26f, 62f, edge)
        }
        c.drawOval(RectF(118f, 96f, 138f, 180f), paint(Color.rgb(130, 118, 96)))
        return b
    }

    private fun glow(core: Int, outer: Int): Bitmap {
        val (b, c) = canvas(256, 256)
        c.drawCircle(128f, 128f, 127f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(128f, 128f, 127f, intArrayOf(core, outer, Color.argb(0, 0, 0, 0)), floatArrayOf(0f, 0.25f, 1f), Shader.TileMode.CLAMP)
        })
        return b
    }
}
