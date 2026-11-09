package com.bivouac.app.ui.route

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import com.bivouac.app.R
import com.bivouac.app.route.revec.RevecLevel
import com.bivouac.app.route.revec.RevecSummaryLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * RIC-23 (lot J) : la bascule des deux niveaux dans la barre du bas. Logique pure de l'autre niveau, puis
 * Compose sous Robolectric : texte combiné et icône quand le choix existe, le bouton rempli appelle la bascule,
 * sans choix ni libellé de niveau ni icône.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class RevecLevelBarTest {

    @get:Rule
    val rule = createComposeRule()

    private val both = listOf(RevecLevel.CLOSE, RevecLevel.TRAILS)

    @Test
    fun otherLevelIsTheOneNotShown() {
        assertEquals(RevecLevel.CLOSE, otherRevecLevel(both, RevecLevel.TRAILS))
        assertEquals(RevecLevel.TRAILS, otherRevecLevel(both, RevecLevel.CLOSE))
        assertNull(otherRevecLevel(listOf(RevecLevel.TRAILS), RevecLevel.TRAILS))
    }

    @Test
    fun barShowsLevelAndSummaryAndTheFilledButtonSwitches() {
        val switched = mutableListOf<RevecLevel>()
        rule.setContent {
            MaterialTheme {
                val shown = RevecLevel.TRAILS
                RouteBottomBar(
                    text = revecLevelBarText(shown, RevecSummaryLine(0, 0.0)),
                    icon = null,
                    onCancel = null,
                    action = ActionIcon(Icons.Default.SwapHoriz, R.string.revec_level_swap_description) {
                        otherRevecLevel(both, shown)?.let { switched += it }
                    },
                )
            }
        }
        rule.onNodeWithText("Par les sentiers · Toute la trace suit des sentiers connus").assertIsDisplayed()
        rule.onNodeWithContentDescription("Changer de niveau").assertIsDisplayed().performClick()
        assertEquals(listOf(RevecLevel.CLOSE), switched)
    }

    @Test
    fun withoutChoiceNeitherLevelLabelNorIcon() {
        rule.setContent {
            MaterialTheme {
                RouteBottomBar(text = stringResource(R.string.revec_result_none), icon = null, onCancel = null)
            }
        }
        rule.onNodeWithText("Toute la trace suit des sentiers connus").assertIsDisplayed()
        rule.onNodeWithText("Par les sentiers", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Au plus près de la trace", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Changer de niveau").assertDoesNotExist()
    }
}
