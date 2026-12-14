package com.unquietmile.app.lab

import com.unquietmile.app.data.FeatureMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SculptureTest {
    @Test fun bundledPlaceholderParses() {
        val p = SculptureLibrary.parse(File("src/main/assets/sculptures/placeholder-three-figures.json").readText())
        assertEquals(3, p.figures.size)
        assertTrue(p.placeholder)
        val ids = p.figures.map { it.id }.toSet()
        assertTrue("every line has a real speaker", p.lines.all { it.speaker in ids })
        assertTrue("lookAt is a figure, the player or nothing", p.lines.all { it.lookAt == null || it.lookAt == "player" || it.lookAt in ids })
    }

    @Test fun headsAreSortedTopToBottomAndBandsStack() {
        val markers = listOf(
            FeatureMarker("c", 0.57f, 0.54f, "Head"),
            FeatureMarker("a", 0.53f, 0.03f, "head"),
            FeatureMarker("x", 0.2f, 0.5f, "Window"),
            FeatureMarker("b", 0.55f, 0.27f, "Head "),
        )
        val l = SculptureLayout.fromMarkers(markers, 3, 1.44f)!!
        assertEquals(listOf(0.03f, 0.27f, 0.54f), l.map { it.headY })
        assertEquals(1f, l[2].bandBottom, 0f)
        assertEquals(l[1].bandTop, l[0].bandBottom, 1e-6f)
        assertTrue(l[0].headR in 0.04f..0.07f)
    }

    @Test fun noHeadsNoLayout() {
        assertNull(SculptureLayout.fromMarkers(listOf(FeatureMarker("x", 0.5f, 0.5f, "Door")), 3, 1f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun wrongFormatIsRejected() {
        SculptureLibrary.parse("""{"format":"something-else","id":"x","figures":[{"id":"a"}]}""")
    }
}
