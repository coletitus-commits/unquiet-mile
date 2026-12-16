package com.unquietmile.app.field.ar

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.Surface
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.unquietmile.app.field.Effect
import com.unquietmile.app.field.Entity
import com.unquietmile.app.field.FieldWorld
import com.unquietmile.app.field.Kind
import com.unquietmile.app.field.Placer
import com.unquietmile.app.field.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws the Field each frame on the GL thread: the live ARCore camera picture (turned into the
 * Veil by a shader), then every placed thing at its anchor. Also feeds the game rules the
 * camera pose and how much lantern light falls on each thing.
 */
class FieldRenderer(private val ctl: FieldController) : GLSurfaceView.Renderer {
    private var width = 1
    private var height = 1
    private var geometryChanged = true
    private var cameraTexture = 0
    private var textureSetFor: Session? = null
    private var bgProgram = 0
    private var spriteProgram = 0
    private var portalProgram = 0
    private var meshProgram = 0
    private val textures = HashMap<Kind, Int>()

    private val quadNdc = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val quadTex = floatBuffer(FloatArray(8))
    /** A unit card standing on its bottom edge: x -0.5..0.5, y 0..1, picture top at v=0. */
    private val card = floatBuffer(floatArrayOf(
        -0.5f, 0f, 0f, 0f, 1f,
        0.5f, 0f, 0f, 1f, 1f,
        -0.5f, 1f, 0f, 0f, 0f,
        0.5f, 1f, 0f, 1f, 0f,
    ))
    private val octahedron = buildOctahedron()

    private val view = FloatArray(16)
    private val proj = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val tmp = FloatArray(4)
    private val clip = FloatArray(4)

    private var lastNanos = 0L
    private var lanternK = 0f
    private var lastPublish = 0L
    private var camPos = Vec3.ZERO
    private var camFwd = Vec3(0f, 0f, -1f)

    private class Screen(val x: Float, val y: Float, val r: Float, val inFront: Boolean, val dist: Float)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        cameraTexture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        textureSetFor = null

        bgProgram = Shaders.program(Shaders.BG_VERTEX, Shaders.BG_FRAGMENT)
        spriteProgram = Shaders.program(Shaders.SPRITE_VERTEX, Shaders.SPRITE_FRAGMENT)
        portalProgram = Shaders.program(Shaders.SPRITE_VERTEX, Shaders.PORTAL_FRAGMENT)
        meshProgram = Shaders.program(Shaders.MESH_VERTEX, Shaders.MESH_FRAGMENT)

        textures.clear()
        for (k in Kind.entries) {
            val bmp = Sprites.draw(k)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            bmp.recycle()
            textures[k] = ids[0]
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = max(1, w); height = max(1, h)
        GLES20.glViewport(0, 0, width, height)
        geometryChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val session = ctl.session ?: return
        if (textureSetFor !== session) { session.setCameraTextureName(cameraTexture); textureSetFor = session; geometryChanged = true }
        if (geometryChanged) { session.setDisplayGeometry(Surface.ROTATION_0, width, height); geometryChanged = false }
        val frame = try { session.update() } catch (e: Exception) { return }
        if (frame.hasDisplayGeometryChanged()) {
            quadNdc.position(0); quadTex.position(0)
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quadNdc, Coordinates2d.TEXTURE_NORMALIZED, quadTex)
        }
        if (frame.timestamp == 0L) return

        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastNanos = now

        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        val world = ctl.world
        val screens = HashMap<Int, Screen>()
        var surfaces = 0

        if (tracking) {
            camera.getViewMatrix(view, 0)
            camera.getProjectionMatrix(proj, 0, 0.05f, 80f)
            Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
            val p = camera.pose
            camPos = Vec3(p.tx(), p.ty(), p.tz())
            val z = p.zAxis
            camFwd = Vec3(-z[0], -z[1], -z[2])
            surfaces = session.getAllTrackables(Plane::class.java).count { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }
        }

        synchronized(world) {
            if (tracking) {
                runCommands(session, frame, world)
                for (req in world.spawnRequests) spawn(session, world, req.kind, req.at, req.yaw)
                world.spawnRequests.clear()
                syncAnchors(world)
                lightEntities(world, screens)
            }
            world.tick(dt, camPos, camFwd)
            lanternK += ((if (world.lantern) 1f else 0f) - lanternK).coerceIn(-dt / 0.35f, dt / 0.5f)
            for (s in world.sounds) ctl.audio.play(s)
            world.sounds.clear()
            ctl.audio.drone = world.veil
            ctl.audio.lantern = lanternK
            ctl.audio.flicker = world.lanternFlicker()
            ctl.audio.whispers = world.effectLevel(Effect.WHISPERS) * world.veil

            drawBackground(world)
            if (tracking && world.veil > 0.01f) drawEntities(world)
        }

        if (now - lastPublish > 66_000_000L) {
            lastPublish = now
            publish(world, camera, tracking, surfaces, screens)
        }
    }

    // ---------------------------------------------------------------- spawning and anchors

    private fun runCommands(session: Session, frame: Frame, world: FieldWorld) {
        while (true) {
            val cmd = ctl.commands.poll() ?: break
            val floor = floorY(session)
            when (cmd) {
                is FieldCommand.SpawnTestSet -> for ((kind, dist, angle) in Placer.testSet) {
                    val pl = Placer.place(kind, camPos, camFwd, floor, dist, angle)
                    spawn(session, world, kind, pl.pos, pl.yaw)
                }
                is FieldCommand.SpawnAhead -> {
                    val hit = surfaceAhead(frame)
                    if (hit != null) {
                        val at = Vec3(hit.tx(), hit.ty(), hit.tz())
                        val toCam = (camPos - at).flat()
                        spawn(session, world, cmd.kind, at, atan2(toCam.x, toCam.z))
                    } else {
                        val pl = Placer.place(cmd.kind, camPos, camFwd, floor, Placer.defaultDistance(cmd.kind), 0f)
                        spawn(session, world, cmd.kind, pl.pos, pl.yaw)
                    }
                }
            }
        }
    }

    /** The ground (or a step) you're pointing at, if tracking has found it, within 8 m. */
    private fun surfaceAhead(frame: Frame): Pose? {
        for (hit in frame.hitTest(width / 2f, height * 0.6f)) {
            val t = hit.trackable
            if (t is Plane && t.type == Plane.Type.HORIZONTAL_UPWARD_FACING && t.isPoseInPolygon(hit.hitPose) && hit.distance in 0.5f..8f) {
                return hit.hitPose
            }
        }
        return null
    }

    /** Best guess at floor height: a found ground surface about a body-height down, else 1.45 m below the phone. */
    private fun floorY(session: Session): Float {
        val guess = camPos.y - 1.45f
        var best: Float? = null
        for (p in session.getAllTrackables(Plane::class.java)) {
            if (p.trackingState != TrackingState.TRACKING || p.subsumedBy != null || p.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
            val y = p.centerPose.ty()
            if (y > camPos.y - 0.6f) continue
            if (best == null || abs(y - guess) < abs(best - guess)) best = y
        }
        return best ?: guess
    }

    private fun spawn(session: Session, world: FieldWorld, kind: Kind, at: Vec3, yaw: Float) {
        val anchor = runCatching { session.createAnchor(Pose.makeTranslation(at.x, at.y, at.z)) }.getOrNull() ?: return
        val e = world.add(kind, at, yaw)
        ctl.anchors[e.id] = anchor
    }

    private fun syncAnchors(world: FieldWorld) {
        val alive = world.entities.mapTo(HashSet()) { it.id }
        val it = ctl.anchors.entries.iterator()
        while (it.hasNext()) {
            val (id, a) = it.next()
            if (id !in alive) { a.detach(); it.remove() }
        }
        for (e in world.entities) {
            val a = ctl.anchors[e.id] ?: continue
            when (a.trackingState) {
                TrackingState.TRACKING -> { val p = a.pose; e.home = Vec3(p.tx(), p.ty(), p.tz()) }
                TrackingState.STOPPED -> world.remove(e.id)
                else -> Unit
            }
        }
    }

    // ---------------------------------------------------------------- lantern light

    private fun centreOf(e: Entity): Vec3 {
        val k = e.kind
        val up = if (k == Kind.SYMBOL) 0.02f else k.hover + k.height / 2f
        return e.position() + Vec3(0f, up, 0f)
    }

    private fun project(p: Vec3, halfHeight: Float): Screen {
        tmp[0] = p.x; tmp[1] = p.y; tmp[2] = p.z; tmp[3] = 1f
        Matrix.multiplyMV(clip, 0, viewProj, 0, tmp, 0)
        val w = clip[3]
        val dist = (p - camPos).length()
        if (w <= 0.05f) return Screen(0f, 0f, 0f, false, dist)
        val sx = (clip[0] / w * 0.5f + 0.5f) * width
        val sy = (1f - (clip[1] / w * 0.5f + 0.5f)) * height
        val r = halfHeight * proj[5] / w * height / 2f
        return Screen(sx, sy, r, true, dist)
    }

    private fun lightEntities(world: FieldWorld, screens: HashMap<Int, Screen>) {
        val bx = ctl.beamX * width; val by = ctl.beamY * height; val br = ctl.beamR * height
        for (e in world.entities) {
            val half = if (e.kind == Kind.SYMBOL) e.kind.width / 2f else max(e.kind.width, e.kind.height) / 2f
            val s = project(centreOf(e), half)
            screens[e.id] = s
            e.lit = if (!s.inFront || lanternK < 0.05f) 0f else {
                val d = max(0f, hypot(s.x - bx, s.y - by) - s.r * 0.6f)
                (1f - smoothstep(br * 0.45f, br, d)) * lanternK
            }
        }
    }

    // ---------------------------------------------------------------- drawing

    private fun drawBackground(world: FieldWorld) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(bgProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
        u1i(bgProgram, "uTex", 0)
        u1f(bgProgram, "uVeil", smooth(world.veil))
        u1f(bgProgram, "uLantern", lanternK)
        u1f(bgProgram, "uTime", world.time % 1000f)
        u1f(bgProgram, "uFog", world.effectLevel(Effect.FOG))
        u1f(bgProgram, "uTremor", world.effectLevel(Effect.TREMOR))
        u1f(bgProgram, "uFrost", world.effectLevel(Effect.FROST))
        u1f(bgProgram, "uDeepen", world.effectLevel(Effect.DEEPEN))
        u1f(bgProgram, "uFlicker", world.lanternFlicker())
        GLES20.glUniform2f(GLES20.glGetUniformLocation(bgProgram, "uLight"), ctl.beamX, 1f - ctl.beamY)
        u1f(bgProgram, "uLightR", ctl.beamR * world.lanternFlicker().coerceAtMost(1f))
        u1f(bgProgram, "uAspect", width.toFloat() / height)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(bgProgram, "uTexel"), 1.5f / 1080f, 1.5f / 1440f)
        attrib(bgProgram, "aPos", quadNdc, 2, 0, 0)
        attrib(bgProgram, "aTex", quadTex, 2, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawEntities(world: FieldWorld) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val veilA = smooth(((world.veil - 0.35f) / 0.65f).coerceIn(0f, 1f))
        val sorted = world.entities.sortedByDescending { (it.position() - camPos).length() }
        for (e in sorted) {
            if (e.form <= 0.001f) continue
            val k = e.kind
            val t = e.age
            val pos = e.position()
            val toCam = (camPos - pos).flat()
            val face = atan2(toCam.x, toCam.z)
            when (k) {
                Kind.DOORWAY -> {
                    cardModel(pos, e.yaw, k.width, k.height)
                    drawPortal(world, e, veilA)
                    drawSprite(world, e, veilA)
                }
                Kind.SYMBOL -> {
                    val spin = e.yaw + if (e.activated) t * 0.25f else 0f
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, pos.x, pos.y + 0.015f, pos.z)
                    Matrix.rotateM(model, 0, Math.toDegrees(spin.toDouble()).toFloat(), 0f, 1f, 0f)
                    Matrix.rotateM(model, 0, -90f, 1f, 0f, 0f)
                    Matrix.scaleM(model, 0, k.width, k.height, 1f)
                    Matrix.translateM(model, 0, 0f, -0.5f, 0f)
                    drawSprite(world, e, veilA * (if (e.activated) 0.85f + 0.15f * sin(t * 3f) else 0.8f))
                }
                Kind.ARTIFACT -> {
                    val bob = sin(t * 1.6f) * 0.05f
                    val c = pos + Vec3(0f, k.hover + bob, 0f)
                    cardModel(c + Vec3(0f, -0.3f, 0f), face, 0.6f, 0.6f)
                    drawSprite(world, e, veilA * 0.8f)
                    Matrix.setIdentityM(model, 0)
                    Matrix.translateM(model, 0, c.x, c.y, c.z)
                    Matrix.rotateM(model, 0, t * 50f, 0f, 1f, 0f)
                    Matrix.rotateM(model, 0, 18f, 1f, 0f, 0f)
                    Matrix.scaleM(model, 0, k.width, k.height, k.width)
                    drawMesh(world, e, veilA)
                }
                else -> {
                    var w = k.width; var h = k.height
                    var lift = k.hover
                    when (k) {
                        Kind.GHOST -> lift += sin(t * 1.3f) * 0.08f
                        Kind.MOTH -> { w *= 0.55f + 0.45f * abs(sin(t * 14f)); lift += sin(t * 3.1f) * 0.06f }
                        Kind.EYES -> if ((t % 4.3f) < 0.14f) h *= 0.12f
                        Kind.WISP -> { val p = 1f + 0.12f * sin(t * 2.4f); w *= p; h *= p }
                        Kind.GARGOYLE -> h *= 1f + 0.008f * sin(t * 0.9f)
                        else -> Unit
                    }
                    cardModel(pos + Vec3(0f, lift, 0f), face, w, h)
                    drawSprite(world, e, veilA * if (k == Kind.GHOST) 0.88f else 1f)
                }
            }
        }
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun cardModel(pos: Vec3, yaw: Float, w: Float, h: Float) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, pos.x, pos.y, pos.z)
        Matrix.rotateM(model, 0, Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.scaleM(model, 0, w, h, 1f)
    }

    private fun presence(program: Int, world: FieldWorld, e: Entity, alpha: Float) {
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
        u1f(program, "uAlpha", alpha)
        u1f(program, "uForm", e.form)
        u1f(program, "uConcealed", if (e.revealed) 0f else 1f)
        u1f(program, "uLanternK", lanternK)
        u1f(program, "uDarkFloor", if (e.kind.glows || (e.kind == Kind.SYMBOL && e.activated)) 0.7f else 0.2f)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uLightPx"), ctl.beamX * width, (1f - ctl.beamY) * height)
        u1f(program, "uLightRpx", ctl.beamR * height * world.lanternFlicker().coerceAtMost(1f))
        u1f(program, "uTime", e.age % 1000f)
    }

    private fun drawSprite(world: FieldWorld, e: Entity, alpha: Float) {
        val p = spriteProgram
        GLES20.glUseProgram(p)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[e.kind] ?: return)
        u1i(p, "uTex", 0)
        presence(p, world, e, alpha)
        u1f(p, "uWobble", if (e.kind == Kind.GHOST && !e.frozen) 1f + e.agitation else 0f)
        u1f(p, "uGlow", when (e.kind) { Kind.SYMBOL -> if (e.activated) 1f else 0.3f; Kind.WISP, Kind.EYES -> 0.6f; else -> 0f })
        u1f(p, "uEyes", if (e.kind == Kind.GARGOYLE) e.agitation else 0f)
        u1f(p, "uTint", if (e.frozen) 1f else 0f)
        attrib(p, "aPos", card, 3, 20, 0)
        attrib(p, "aUv", card, 2, 20, 3)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawPortal(world: FieldWorld, e: Entity, alpha: Float) {
        val p = portalProgram
        GLES20.glUseProgram(p)
        presence(p, world, e, alpha)
        u1f(p, "uOpen", e.open)
        attrib(p, "aPos", card, 3, 20, 0)
        attrib(p, "aUv", card, 2, 20, 3)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawMesh(world: FieldWorld, e: Entity, alpha: Float) {
        val p = meshProgram
        GLES20.glUseProgram(p)
        presence(p, world, e, alpha)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(p, "uModel"), 1, false, model, 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(p, "uViewDir"), camFwd.x, camFwd.y, camFwd.z)
        attrib(p, "aPos", octahedron, 3, 24, 0)
        attrib(p, "aNormal", octahedron, 3, 24, 3)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 24)
    }

    // ---------------------------------------------------------------- snapshot for the UI

    private fun publish(world: FieldWorld, camera: com.google.ar.core.Camera, tracking: Boolean, surfaces: Int, screens: Map<Int, Screen>) {
        val hint = if (tracking) null else when (camera.trackingFailureReason) {
            TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark for the camera to find its footing."
            TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too quickly. Hold the phone steadier."
            TrackingFailureReason.INSUFFICIENT_FEATURES -> "Point at the ground or something with detail."
            TrackingFailureReason.CAMERA_UNAVAILABLE -> "The camera is in use by something else."
            TrackingFailureReason.BAD_STATE -> "AR lost its place. Try leaving and reopening the Field."
            else -> "Sweep the phone slowly across the ground to get your bearings."
        }
        val snap = synchronized(world) {
            val vis = world.entities.mapNotNull { e ->
                val s = screens[e.id] ?: return@mapNotNull null
                if (!s.inFront || !world.interactable(e)) return@mapNotNull null
                if (s.x < -s.r || s.x > width + s.r || s.y < -s.r || s.y > height + s.r) return@mapNotNull null
                EntityView(e.id, e.kind, s.x, s.y, max(s.r, 40f), s.dist, e.lit)
            }
            FieldSnapshot(
                tracking = tracking, trackingHint = hint, surfaces = surfaces,
                speed = world.motion.speed, motion = world.motion.state,
                veil = world.veil, veilOn = world.veilOn, lantern = world.lantern,
                things = world.entities.size, visible = vis, width = width, height = height,
                noticeSerial = world.noticeSerial, interruptions = world.interruptions,
                queued = ctl.commands.size,
            )
        }
        ctl.publish(snap)
    }

    // ---------------------------------------------------------------- GL helpers

    private fun u1f(p: Int, name: String, v: Float) = GLES20.glUniform1f(GLES20.glGetUniformLocation(p, name), v)
    private fun u1i(p: Int, name: String, v: Int) = GLES20.glUniform1i(GLES20.glGetUniformLocation(p, name), v)

    private fun attrib(p: Int, name: String, buf: FloatBuffer, size: Int, stride: Int, offsetFloats: Int) {
        val loc = GLES20.glGetAttribLocation(p, name)
        if (loc < 0) return
        buf.position(offsetFloats)
        GLES20.glVertexAttribPointer(loc, size, GLES20.GL_FLOAT, false, stride, buf)
        GLES20.glEnableVertexAttribArray(loc)
    }

    private fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    private fun smoothstep(a: Float, b: Float, x: Float): Float = smooth((x - a) / (b - a))

    companion object {
        private fun floatBuffer(data: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }

        /** A stretched eight-faced crystal, flat-shaded: position xyz + normal xyz per vertex. */
        private fun buildOctahedron(): FloatBuffer {
            val top = Vec3(0f, 0.7f, 0f); val bottom = Vec3(0f, -0.7f, 0f)
            val ring = listOf(Vec3(0.5f, 0f, 0f), Vec3(0f, 0f, 0.5f), Vec3(-0.5f, 0f, 0f), Vec3(0f, 0f, -0.5f))
            val out = ArrayList<Float>()
            fun tri(a: Vec3, b: Vec3, c: Vec3) {
                val u = b - a; val v = c - a
                var n = Vec3(u.y * v.z - u.z * v.y, u.z * v.x - u.x * v.z, u.x * v.y - u.y * v.x).normalized()
                val mid = (a + b + c) * (1f / 3f)
                if (n.x * mid.x + n.y * mid.y + n.z * mid.z < 0f) n = n * -1f
                for (p in listOf(a, b, c)) { out += p.x; out += p.y; out += p.z; out += n.x; out += n.y; out += n.z }
            }
            for (i in 0 until 4) {
                val a = ring[i]; val b = ring[(i + 1) % 4]
                tri(top, a, b); tri(bottom, b, a)
            }
            return floatBuffer(out.toFloatArray())
        }
    }
}
