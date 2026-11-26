package com.bivouac.app.ui.gpximport

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.bivouac.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * RIC-23 (lots D et N3) : le bouton flottant unique de la banque et son menu, sous Robolectric.
 * Lot D : horloge de composition à la main, la largeur varie sans recul ni saut entre la taille d'une
 * icône (56 dp) et celle du bouton déplié. Lot N3 : un bouton, un menu à deux actions, quatre façons
 * de le fermer.
 */
@RunWith(RobolectricTestRunner::class)
class BankFloatingButtonsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fabLabel = context.getString(R.string.gpximport_bank_fab_label)
    private val openLabel = context.getString(R.string.gpximport_open_track_button)
    private val createLabel = context.getString(R.string.route_create_button)
    private val closeDescription = context.getString(R.string.common_close_description)

    private var created = 0
    private var opened = 0
    private var mapTouches = 0

    private fun setContent(expanded: Boolean = true) {
        rule.setContent {
            MaterialTheme {
                // La « carte » dessous : ses touchers ne doivent pas être atteints menu ouvert.
                Box(Modifier.fillMaxSize().clickable { mapTouches++ }) {
                    BankFloatingButtons(expanded = expanded, onCreateRouteClick = { created++ }, onOpenClick = { opened++ })
                }
            }
        }
    }

    /** Largeur du bouton, repéré par son libellé (le nœud fusionné du bouton). */
    private fun fabWidth(): Dp = rule.onNodeWithText(fabLabel).getBoundsInRoot().width

    private fun assertMenuClosed() {
        rule.onAllNodesWithText(openLabel).assertCountEquals(0)
        rule.onAllNodesWithText(createLabel).assertCountEquals(0)
        rule.onNodeWithText(fabLabel).assertIsDisplayed()
    }

    private fun openMenu() {
        rule.onNodeWithText(fabLabel).performClick()
        rule.waitForIdle()
    }

    @Test
    fun onlyOneButtonCarriesTheLabel() {
        setContent()
        rule.onAllNodesWithText(fabLabel).assertCountEquals(1)
        rule.onAllNodesWithText(openLabel).assertCountEquals(0)
        rule.onAllNodesWithText(createLabel).assertCountEquals(0)
    }

    @Test
    fun aTouchOpensTheMenuWithTheTwoActionsAndACross() {
        setContent()
        openMenu()
        rule.onNodeWithText(openLabel).assertIsDisplayed()
        rule.onNodeWithText(createLabel).assertIsDisplayed()
        rule.onNodeWithContentDescription(closeDescription).assertIsDisplayed()
        rule.onAllNodesWithText(fabLabel).assertCountEquals(0)
        // Au-dessus du bouton, « Charger » au-dessus de « Créer ».
        val open = rule.onNodeWithText(openLabel).getBoundsInRoot()
        val create = rule.onNodeWithText(createLabel).getBoundsInRoot()
        val cross = rule.onNodeWithContentDescription(closeDescription).getBoundsInRoot()
        assertTrue(open.bottom <= create.top)
        assertTrue(create.bottom <= cross.top)
        assertEquals(8f, (create.top - open.bottom).value, 0.5f)
    }

    @Test
    fun openingTheMenuKeepsFiftySixDpHighChips() {
        setContent()
        openMenu()
        listOf(rule.onNodeWithText(openLabel), rule.onNodeWithText(createLabel), rule.onNodeWithContentDescription(closeDescription))
            .forEach { assertEquals(56f, it.getBoundsInRoot().height.value, 0.5f) }
    }

    @Test
    fun theLoadActionCallsItsCallbackAndClosesTheMenu() {
        setContent()
        openMenu()
        rule.onNodeWithText(openLabel).performClick()
        rule.waitForIdle()
        assertEquals(1, opened)
        assertEquals(0, created)
        assertMenuClosed()
    }

    @Test
    fun theCreateActionCallsItsCallbackAndClosesTheMenu() {
        setContent()
        openMenu()
        rule.onNodeWithText(createLabel).performClick()
        rule.waitForIdle()
        assertEquals(1, created)
        assertEquals(0, opened)
        assertMenuClosed()
    }

    @Test
    fun theCrossClosesTheMenuWithoutCallingAnything() {
        setContent()
        openMenu()
        rule.onNodeWithContentDescription(closeDescription).performClick()
        rule.waitForIdle()
        assertEquals(0, opened)
        assertEquals(0, created)
        assertEquals(0, mapTouches)
        assertMenuClosed()
    }

    @Test
    fun aTouchElsewhereClosesTheMenuAndDoesNotReachTheMap() {
        setContent()
        openMenu()
        rule.onNodeWithText(createLabel).assertIsDisplayed()
        // Coin haut gauche : loin du bouton et du menu, en bas à droite.
        rule.onRoot().performTouchInput { click(topLeft + Offset(20f, 20f)) }
        rule.waitForIdle()
        assertEquals(0, mapTouches)
        assertEquals(0, opened)
        assertEquals(0, created)
        assertMenuClosed()
    }

    @Test
    fun theBackGestureClosesTheMenu() {
        setContent()
        openMenu()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(0, opened)
        assertEquals(0, created)
        assertMenuClosed()
    }

    @Test
    fun whenFoldedTheButtonOpensTheMenuToo() {
        setContent(expanded = false)
        rule.waitForIdle()
        // Replié : le libellé reste dans l'arbre d'accessibilité, le bouton fait 56 dp.
        assertEquals(56f, fabWidth().value, 0.5f)
        rule.onNodeWithText(fabLabel).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(openLabel).assertIsDisplayed()
        rule.onNodeWithText(createLabel).assertIsDisplayed()
    }

    @Test
    fun theButtonKeepsMovingWithoutAJumpWhenFoldingAndUnfolding() {
        var expanded by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                BankFloatingButtons(expanded = expanded, onCreateRouteClick = {}, onOpenClick = {})
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(1_000)
        val full = fabWidth()
        assertTrue("déplié : plus large qu'une icône", full > 56.dp)

        // Repli, image par image.
        expanded = false
        val folding = mutableListOf(full.value)
        repeat(60) {
            rule.mainClock.advanceTimeBy(16)
            folding += fabWidth().value
        }
        assertMonotoneWithoutJump(folding, decreasing = true)
        assertEquals("replié : la taille d'une icône", 56f, folding.last(), 0.5f)

        // Déploiement, image par image.
        expanded = true
        val unfolding = mutableListOf(folding.last())
        repeat(60) {
            rule.mainClock.advanceTimeBy(16)
            unfolding += fabWidth().value
        }
        assertMonotoneWithoutJump(unfolding, decreasing = false)
        assertEquals("déployé : la largeur pleine", full.value, unfolding.last(), 0.5f)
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
