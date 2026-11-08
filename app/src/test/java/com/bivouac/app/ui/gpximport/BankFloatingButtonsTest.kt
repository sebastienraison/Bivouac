package com.bivouac.app.ui.gpximport

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lot D) : la saccade des boutons flottants de la banque, sous Robolectric, horloge de
 * composition à la main : à chaque image du repli et du déploiement, les deux boutons ont la même
 * largeur, qui varie sans recul ni saut entre la taille d'une icône (56 dp) et celle du plus large.
 * Ce que la recette S22 du 07/11 montrait image par image (bouton à mi-largeur 0,4 s, puis saut).
 */
@RunWith(RobolectricTestRunner::class)
class BankFloatingButtonsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun widths(): List<Dp> =
        rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().indices.map { rule.onAllNodes(hasClickAction())[it].getBoundsInRoot().width }

    @Test
    fun bothButtonsKeepTheSameWidthAndMoveWithoutAJumpWhenFoldingAndUnfolding() {
        var expanded by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                BankFloatingButtons(expanded = expanded, onCreateRouteClick = {}, onOpenClick = {})
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(1_000)
        val full = widths()
        assertEquals(2, full.size)
        assertEquals("dépliés : même largeur", full[0].value, full[1].value, 0.5f)
        assertTrue("dépliés : plus larges qu'une icône", full[0] > 56.dp)

        // Repli, image par image.
        expanded = false
        val folding = mutableListOf(full[0].value)
        repeat(60) {
            rule.mainClock.advanceTimeBy(16)
            val w = widths()
            assertEquals("même largeur à chaque image", w[0].value, w[1].value, 0.5f)
            folding += w[0].value
        }
        assertMonotoneWithoutJump(folding, decreasing = true)
        assertEquals("replié : la taille d'une icône", 56f, folding.last(), 0.5f)

        // Déploiement, image par image.
        expanded = true
        val unfolding = mutableListOf(folding.last())
        repeat(60) {
            rule.mainClock.advanceTimeBy(16)
            val w = widths()
            assertEquals("même largeur à chaque image", w[0].value, w[1].value, 0.5f)
            unfolding += w[0].value
        }
        assertMonotoneWithoutJump(unfolding, decreasing = false)
        assertEquals("déployé : le plus large", full[0].value, unfolding.last(), 0.5f)
    }

    /** Pas de recul (hors rebond du ressort, inférieur à 1 dp) et aucune image qui franchit la moitié de la course. */
    private fun assertMonotoneWithoutJump(samples: List<Float>, decreasing: Boolean) {
        val span = Math.abs(samples.first() - samples.last())
        for (i in 1 until samples.size) {
            val step = if (decreasing) samples[i - 1] - samples[i] else samples[i] - samples[i - 1]
            assertTrue("recul à l'image $i : ${samples[i - 1]} -> ${samples[i]}", step >= -1f)
            assertTrue("saut à l'image $i : ${samples[i - 1]} -> ${samples[i]} (course $span)", step <= span * 0.5f)
        }
    }
}
