package com.bivouac.app.ui.gpximport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RIC-23 (lot D) : la largeur commune des deux boutons flottants de la banque, de la taille d'une
 * icône à celle du plus large, sans saut : continue et monotone sur toute l'animation.
 */
class CommonFabWidthTest {

    @Test
    fun endsAreTheIconSizeAndTheWidestButton() {
        assertEquals(168, commonFabWidthPx(collapsedPx = 168, expandedPx = 600, progress = 0f))
        assertEquals(600, commonFabWidthPx(collapsedPx = 168, expandedPx = 600, progress = 1f))
    }

    @Test
    fun noJumpAndMonotoneBetweenTheEnds() {
        var previous = commonFabWidthPx(168, 600, 0f)
        for (i in 1..100) {
            val width = commonFabWidthPx(168, 600, i / 100f)
            assertTrue("pas de recul", width >= previous)
            assertTrue("pas de saut de plus de 5 px par centième", width - previous <= 5)
            previous = width
        }
        assertEquals(600, previous)
    }

    @Test
    fun aSpringOvershootNeverWidensOrNarrowsBeyondTheEnds() {
        assertEquals(600, commonFabWidthPx(168, 600, 1.004f))
        assertEquals(168, commonFabWidthPx(168, 600, -0.01f))
    }

    @Test
    fun contentNarrowerThanAnIconStaysAnIcon() {
        assertEquals(168, commonFabWidthPx(168, 100, 1f))
    }
}
