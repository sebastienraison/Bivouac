package com.bivouac.app.ui.route

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bivouac.app.route.revec.RevecLevel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * RIC-23 (lot I) : le contrôle à deux positions du mode résultat, sous Robolectric. Les libellés de
 * l'inventaire v30, la position affichée sélectionnée, l'autre qui appelle la bascule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class RevecLevelSelectorTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun bothLevelsAreShownTrailsSelectedAndTheOtherOneSwitches() {
        val selected = mutableListOf<RevecLevel>()
        rule.setContent {
            MaterialTheme {
                RevecLevelSelector(levels = listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), shown = RevecLevel.TRAILS, onSelect = { selected += it })
            }
        }
        rule.onNodeWithText("Par les sentiers").assertIsSelected()
        rule.onNodeWithText("Au plus près de la trace").assertIsNotSelected()
        rule.onNodeWithText("Par les sentiers").performClick()
        assertEquals("toucher la position affichée ne fait rien", emptyList<RevecLevel>(), selected)
        rule.onNodeWithText("Au plus près de la trace").performClick()
        assertEquals(listOf(RevecLevel.CLOSE), selected)
    }
}
