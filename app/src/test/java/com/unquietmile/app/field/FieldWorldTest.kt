package com.unquietmile.app.field

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin

class FieldWorldTest {
    private val fwd = Vec3(0f, 0f, -1f)

    /** Stand still (with hand jitter) long enough to settle. */
    private fun settle(w: FieldWorld, seconds: Float = 2.5f, at: Vec3 = Vec3.ZERO) {
        var t = 0f
        while (t < seconds) { w.tick(1f / 30f, at + Vec3(sin(t * 9f) * 0.01f, 0f, 0f), fwd); t += 1f / 30f }
    }

    private fun walk(w: FieldWorld, seconds: Float, speed: Float = 1.3f): Vec3 {
        var t = 0f; var p = Vec3.ZERO
        while (t < seconds) { p = Vec3(0f, 0f, -speed * t); w.tick(1f / 30f, p, fwd); t += 1f / 30f }
        return p
    }

    @Test fun standingStillWithJitterIsStill() {
        val m = MotionGuard()
        var t = 0f
        while (t < 3f) { m.feed(t, Vec3(sin(t * 11f) * 0.03f, sin(t * 5f) * 0.2f, 0f)); t += 1f / 30f }
        assertEquals(MotionGuard.State.STILL, m.state)
    }

    @Test fun walkingIsDetectedAfterSustain() {
        val m = MotionGuard()
        var t = 0f
        while (t < 2f) { m.feed(t, Vec3.ZERO); t += 1f / 30f }
        assertEquals(MotionGuard.State.STILL, m.state)
        val start = t
        while (t < start + 0.6f) { m.feed(t, Vec3(0f, 0f, -(t - start) * 1.3f)); t += 1f / 30f }
        assertEquals(MotionGuard.State.STILL, m.state)
        while (t < start + 4f) { m.feed(t, Vec3(0f, 0f, -(t - start) * 1.3f)); t += 1f / 30f }
        assertEquals(MotionGuard.State.WALKING, m.state)
    }

    @Test fun trackingJumpIsNotWalking() {
        val m = MotionGuard()
        var t = 0f
        while (t < 2f) { m.feed(t, Vec3.ZERO); t += 1f / 30f }
        while (t < 5f) { m.feed(t, Vec3(3f, 0f, 0f)); t += 1f / 30f }
        assertEquals(MotionGuard.State.STILL, m.state)
    }

    @Test fun spectaclesNeedStillnessAndWalkingLiftsThem() {
        val w = FieldWorld(seed = 1)
        assertNotNull(w.setVeil(true))
        settle(w)
        assertNull(w.setVeil(true))
        assertNull(w.setLantern(true))
        settle(w, 1.5f)
        assertTrue(w.veil > 0.95f)
        val before = w.interruptions
        walk(w, 4f)
        assertFalse(w.veilOn)
        assertFalse(w.lantern)
        assertTrue(w.interruptions > before)
        assertNotNull(w.setVeil(true))
    }

    @Test fun lanternOnlyInTheVeil() {
        val w = FieldWorld(seed = 1)
        settle(w)
        assertNotNull(w.setLantern(true))
    }

    @Test fun concealedThingsAppearOnlyInLanternLight() {
        val w = FieldWorld(seed = 1)
        settle(w)
        w.setVeil(true)
        val a = w.add(Kind.ARTIFACT, Vec3(0f, 0f, -2f), 0f)
        assertFalse(a.revealed)
        a.lit = 1f
        settle(w, 1.5f)
        assertFalse("no lantern, no reveal", a.revealed)
        w.setLantern(true)
        a.lit = 1f
        settle(w, 1.0f)
        assertTrue(a.revealed)
        assertTrue(w.sounds.contains(Sfx.CHIME))
    }

    @Test fun forkOpensDoorwayWhichReleasesAnArtifact() {
        val w = FieldWorld(seed = 1)
        settle(w)
        w.setVeil(true)
        settle(w, 1.5f)
        val d = w.add(Kind.DOORWAY, Vec3(0f, 0f, -3f), 0f)
        settle(w, 1.5f)
        w.tool = Tool.FORK
        assertTrue(w.actionsFor(d).contains(Action.USE_TOOL))
        w.perform(d, Action.USE_TOOL)
        assertTrue(d.activated)
        settle(w, 3.5f)
        assertEquals(1f, d.open, 0.001f)
        assertEquals(Kind.ARTIFACT, w.spawnRequests.single().kind)
    }

    @Test fun disruptorScattersAGhostWhichReforms() {
        val w = FieldWorld(seed = 1)
        settle(w)
        w.setVeil(true)
        val g = w.add(Kind.GHOST, Vec3(0f, 0f, -3f), 0f)
        settle(w, 2f)
        assertTrue(w.interactable(g))
        w.tool = Tool.DISRUPTOR
        w.perform(g, Action.USE_TOOL)
        settle(w, 1.5f)
        assertTrue(g.form < 0.1f)
        settle(w, 6f)
        assertTrue(g.form > 0.9f)
    }

    @Test fun collectingPutsArtifactInSatchel() {
        val w = FieldWorld(seed = 1)
        settle(w)
        w.setVeil(true)
        val a = w.add(Kind.ARTIFACT, Vec3(0f, 0f, -2f), 0f)
        a.revealed = true
        settle(w, 2f)
        w.perform(a, Action.COLLECT)
        assertEquals(1, w.satchel.size)
        settle(w, 2f)
        assertFalse(w.entities.contains(a))
    }

    @Test fun gargoyleOnlyTalksOnceWoken() {
        val w = FieldWorld(seed = 1)
        settle(w)
        w.setVeil(true)
        val g = w.add(Kind.GARGOYLE, Vec3(0f, 0f, -3f), 0f)
        settle(w, 2f)
        assertFalse(w.perform(g, Action.SPEAK).opensDialogue)
        w.tool = Tool.FORK
        w.perform(g, Action.USE_TOOL)
        assertTrue(w.perform(g, Action.SPEAK).opensDialogue)
    }

    @Test fun testSetLandsAtDistanceFacingThePlayer() {
        val cam = Vec3(1f, 1.5f, 2f)
        for ((kind, dist, angle) in Placer.testSet) {
            val p = Placer.place(kind, cam, Vec3(0f, -0.3f, -1f), 0f, dist, angle)
            assertEquals(dist, (p.pos - cam).flat().length(), 0.01f)
            assertEquals(0f, p.pos.y, 0.001f)
            val toCam = (cam - p.pos).flat()
            val diff = abs(atan2(toCam.x, toCam.z) - p.yaw)
            assertTrue(diff < 0.01f)
        }
        // Straight ahead is along the camera's flattened forward.
        val ahead = Placer.place(Kind.GHOST, cam, Vec3(0f, 0f, -1f), 0f, 3f, 0f)
        assertEquals(cam.x, ahead.pos.x, 0.001f)
        assertEquals(cam.z - 3f, ahead.pos.z, 0.001f)
        // Positive angle goes to the camera's right (+x when facing -z).
        val right = Placer.place(Kind.GHOST, cam, Vec3(0f, 0f, -1f), 0f, 3f, 90f)
        assertEquals(cam.x + 3f, right.pos.x, 0.01f)
    }
}
