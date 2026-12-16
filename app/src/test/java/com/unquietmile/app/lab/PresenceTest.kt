package com.unquietmile.app.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PresenceTest {
    @Test fun bundledPlaceholderParses() {
        val p = PresenceLibrary.parse(File("src/main/assets/presence/placeholder-presence.json").readText())
        assertTrue(p.placeholder)
        assertTrue(p.darkness in 0f..1f)
        assertEquals("envelope", p.clue.icon)
    }

    @Test fun minimalFileGetsDefaults() {
        val p = PresenceLibrary.parse("""{"format":"unquiet-mile-presence","id":"presence.002"}""")
        assertEquals(0.96f, p.darkness, 0f)
        assertEquals(1f, p.clue.holdSec, 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun otherFormatsAreRejected() {
        PresenceLibrary.parse("""{"format":"unquiet-mile-sculpture","id":"x"}""")
    }
}
