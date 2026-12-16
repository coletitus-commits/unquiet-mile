package com.unquietmile.app.sandbox

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class SandboxRulesTest {
    private val data = SandboxData(
        Json.parseToJsonElement(File("src/main/assets/sandbox/sandbox.json").readText()).jsonObject,
    )

    private fun rules(s: SandboxState = SandboxState()) = SandboxRules(data, s).also { it.still = true }

    @Test fun sovereignsComeFromDistanceOnly() {
        val r = rules()
        r.s.realMm = SandboxRules.MILE_MM * 2 + 5_000
        assertEquals(200, r.sovereigns())
        r.s.simMm = SandboxRules.MILE_MM / 2
        assertEquals(250, r.sovereigns())
    }

    @Test fun buyingNeedsAStopAndEnoughMoney() {
        val r = rules()
        r.still = false
        assertTrue(runCatching { r.buy("it.lantern") }.isFailure)
        r.still = true
        assertTrue(runCatching { r.buy("it.lantern") }.isFailure)
        r.s.realMm = SandboxRules.MILE_MM
        r.buy("it.lantern")
        assertEquals(60, r.sovereigns())
        assertTrue("it.lantern" in r.owned())
        assertTrue("it.compass" in r.owned()) // starter
    }

    @Test fun explorationMatchesTheBrowserPicks() {
        // Same SHA-256 picks as the browser engine for seed 1897, pack 0.1.0 (checked with Node).
        val r = rules()
        val all = listOf("en.010", "en.011", "en.012", "en.013")
        r.explore(250_000, "0.1.0", 0) { all }
        assertEquals("en.011", r.s.pending?.encounterId)
        r.explore(250_000, "0.1.0", 0) { all }
        assertEquals("en.011", r.s.pending?.encounterId) // never rerolled while one waits
        r.s.pending = null
        r.explore(250_000, "0.1.0", 0) { all }
        assertEquals("en.013", r.s.pending?.encounterId) // bucket 3
        assertEquals(3, r.s.bucketIndex)
    }

    @Test fun banishingAWispWithItsWeakness() {
        val r = rules()
        r.veil = true
        r.startFight("cr.001", forced = false)
        r.confront(Move.Identify)
        assertTrue(r.s.fight!!.identified)
        r.confront(Move.Cast("sp.chime")) // 8 - 4 = 4
        r.confront(Move.Cast("sp.chime")) // 4 - 4 = 0
        assertEquals(0, r.s.fight!!.integrity)
        r.confront(Move.Banish)
        assertNull(r.s.fight)
        assertTrue("cr.001" in r.s.bestiary)
        assertEquals(10, r.sovereigns())
        // Banishing pays once per creature.
        r.startFight("cr.001", forced = false)
        repeat(4) { r.confront(Move.Strike) }
        r.confront(Move.Banish)
        assertEquals(10, r.sovereigns())
    }

    @Test fun identifyNeedsTheVeilOrTheCodex() {
        val r = rules()
        r.startFight("cr.002", forced = false)
        assertTrue(runCatching { r.confront(Move.Identify) }.isFailure)
        r.s.owned += "it.codex"
        r.confront(Move.Use("it.codex"))
        assertTrue(r.s.fight!!.identified)
    }

    @Test fun runningOutOfResolveCostsNothing() {
        val r = rules()
        r.s.realMm = SandboxRules.MILE_MM
        r.startFight("cr.003", forced = false) // attack 4, resolve 12
        repeat(3) { r.confront(Move.Strike) }
        assertNull(r.s.fight)
        assertEquals(100, r.sovereigns())
    }

    @Test fun watchWardsTheFirstBlowAndDefendHalves() {
        val r = rules()
        r.s.owned += "it.watch"
        r.startFight("cr.002", forced = false)
        r.confront(Move.Strike)
        assertEquals(12, r.s.fight!!.resolve) // warded
        r.confront(Move.Defend) // 3 * 0.5 = 1.5 -> 2 (rounded like JavaScript)
        assertEquals(10, r.s.fight!!.resolve)
        r.confront(Move.Retreat)
        assertNull(r.s.fight)
    }

    @Test fun commitmentPaysOncePerWeek() {
        val r = rules()
        val now = ZonedDateTime.of(2026, 12, 16, 12, 0, 0, 0, ZoneId.of("America/Los_Angeles"))
        r.setCommitment(5000, 4_000_000, now)
        assertEquals(0, r.sovereigns())
        r.checkCommitment(5_000_000, now)
        assertEquals(25, r.sovereigns())
        r.checkCommitment(9_000_000, now)
        assertEquals(25, r.sovereigns())
        assertEquals("2026-12-14", SandboxRules.weekKey(now))
    }

    @Test fun rivalsAccrueEvenlyAndWriteOnce() {
        val r = rules()
        val now = ZonedDateTime.of(2026, 12, 14, 12, 0, 0, 0, ZoneId.of("America/Los_Angeles")) // Monday noon
        val crane = data.rivals.first { it.id == "rv.005" }
        assertEquals((5000 * 1000 * 0.5 / 7).toLong(), r.rivalWeekMm(crane, now))
        r.setLeague(true, 400_000, now)
        assertEquals(1, r.s.letters.size)
        assertEquals("rv.005", r.s.letters[0].rival)
        assertEquals(0, r.s.letters[0].quip) // same quip index as the browser
        r.checkLeague(500_000, now)
        assertEquals(1, r.s.letters.size)
    }

    @Test fun tuningIsBounded() {
        val r = rules()
        assertTrue(runCatching { r.setTuning("resolve", 0) }.isFailure)
        r.setTuning("resolve", 20)
        assertEquals(20, r.tuning()["resolve"])
        assertNotNull(r.s.devSave.takeIf { it })
        r.setTuning("reset", null)
        assertEquals(12, r.tuning()["resolve"])
    }
}
