package com.bivouac.app.ui.route

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-258 (lot R2b) : le contenu et les boutons de l'aide des itinéraires (maquette, écran 7). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h1200dp")
class RouteHelpDialogTest {

    @get:Rule
    val rule = createComposeRule()

    private fun show(disabled: Boolean = false, onDismiss: () -> Unit = {}, onDontShow: () -> Unit = {}) = rule.setContent {
        MaterialTheme { RouteHelpDialog(proposalsDisabled = disabled, onDismiss = onDismiss, onDontShowAgain = onDontShow) }
    }

    private fun top(text: String) = rule.onNodeWithText(text, substring = true).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun theHelpReadsTitleIntroLegendLabelsExampleActionsAndSettingsInThatOrder() {
        show()
        rule.onNodeWithText("Choisir un itinéraire").assertIsDisplayed()
        val order = listOf(
            "Chaque tronçon suit l'itinéraire en cours",
            "Classique",
            "Préférer le balisé",
            "Éviter les routes",
            "Plus court",
            "Leur étiquette dit en gras",
            "0,8 km de balisé en plus",
            "mais 200 m de D+ en plus",
            "Toucher une étiquette pour prendre cet itinéraire. Appui long",
            "Réglages, Création de parcours",
        )
        val tops = order.map { top(it) }
        assertEquals("dans l'ordre", tops.sorted(), tops)
        assertTrue("la légende, étiquette d'exemple comprise, est unique", tops.distinct().size == tops.size)
    }

    @Test
    fun withoutTheDisabledLineWhenSuggestionsAreOn() {
        show(disabled = false)
        rule.onNodeWithText("Les itinéraires alternatifs sont désactivés", substring = true).assertDoesNotExist()
    }

    @Test
    fun theDisabledLineComesFirstWhenSuggestionsAreOff() {
        show(disabled = true)
        rule.onNodeWithText("Les itinéraires alternatifs sont désactivés dans les Réglages : appui long sur un tronçon pour changer d'itinéraire.").assertIsDisplayed()
        assertTrue(top("Les itinéraires alternatifs sont désactivés") < top("Chaque tronçon suit l'itinéraire en cours"))
    }

    @Test
    fun okClosesAndDontShowAgainClosesAndRemembersTheChoice() {
        var dismissed = 0
        var dontShow = 0
        show(onDismiss = { dismissed++ }, onDontShow = { dontShow++ })
        rule.onNodeWithText("OK").performClick()
        assertEquals(1, dismissed)
        assertEquals(0, dontShow)
        rule.onNodeWithText("Ne plus afficher").performClick()
        assertEquals(1, dontShow)
    }

    @Test
    @Config(qualifiers = "fr-w411dp-h300dp")
    fun onASmallScreenTheContentScrollsAndTheButtonsStayVisible() {
        show()
        rule.onNodeWithText("OK").assertIsDisplayed()
        rule.onNodeWithText("Ne plus afficher").assertIsDisplayed()
        rule.onNodeWithText("Réglages, Création de parcours", substring = true).assertExists()
    }
}
