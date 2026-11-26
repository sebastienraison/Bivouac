package com.bivouac.app.ui.route

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.TrackPoint
import com.bivouac.app.route.RevecLevelChoice
import com.bivouac.app.route.revec.RevecLevel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-23 (lot L) : le panneau du bas et le dialogue de fermeture, sous Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class RouteCreationPanelTest {

    @get:Rule
    val rule = createComposeRule()

    private val appContext: Context get() = ApplicationProvider.getApplicationContext()
    private val stats = TrackStats(10000.0, 963.0, 960.0, 310)
    private val choice = RevecLevelChoice(listOf(RevecLevel.CLOSE, RevecLevel.TRAILS), RevecLevel.TRAILS)

    private fun setPanel(
        context: ContextLine,
        save: SaveIconState = SaveIconState(true, true),
        isLoop: Boolean = false,
        onSave: () -> Unit = {},
        onQuit: () -> Unit = {},
        onSelect: (RevecLevel) -> Unit = {},
        onCancelMode: () -> Unit = {},
        panelStats: TrackStats = stats,
        profilePoints: List<TrackPoint>? = null,
    ) = rule.setContent {
        MaterialTheme {
            RouteCreationPanel(
                title = R.string.route_create_title,
                stats = panelStats,
                missingElevationLegs = 0,
                pointCount = 6,
                isLoop = isLoop,
                save = save,
                undoEnabled = true,
                context = context,
                onSave = onSave,
                onUndo = {},
                onQuit = onQuit,
                onCancelMode = onCancelMode,
                onSelectLevel = onSelect,
                onTopMeasured = {},
                profilePoints = profilePoints,
            )
        }
    }

    @Test
    fun panelShowsTitleSaveUndoAndQuit() {
        var saved = 0
        var quit = 0
        setPanel(ContextLine.Hint, onSave = { saved++ }, onQuit = { quit++ })
        rule.onNodeWithText("Nouveau parcours").assertIsDisplayed()
        rule.onNodeWithText("6 points").assertIsDisplayed()
        rule.onNodeWithContentDescription("Annuler la dernière action", substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription(appContext.getString(R.string.journal_detail_save_dirty_description)).performClick()
        rule.onNodeWithContentDescription(appContext.getString(R.string.route_create_quit_description)).performClick()
        assertEquals(1, saved)
        assertEquals(1, quit)
    }

    @Test
    fun inactiveSaveIsDisabledAndUsesTheNeutralDescription() {
        setPanel(ContextLine.None, save = SaveIconState(false, false))
        rule.onNodeWithContentDescription(appContext.getString(R.string.common_save_button)).assertIsNotEnabled()
    }

    @Test
    fun loopSubtitleSaysLoop() {
        setPanel(ContextLine.None, isLoop = true)
        rule.onNodeWithText("6 points · boucle").assertIsDisplayed()
    }

    @Test
    fun choiceShowsPromptAndTwoSegmentsAndTheOtherOneSwitches() {
        val selected = mutableListOf<RevecLevel>()
        setPanel(ContextLine.Choice(choice), onSelect = { selected += it })
        rule.onNodeWithText("Suivre au mieux :").assertIsDisplayed()
        rule.onNodeWithText("Sentiers").assertIsDisplayed().performClick()
        assertEquals("le niveau affiché n'appelle rien", emptyList<RevecLevel>(), selected)
        rule.onNodeWithText("Trace").assertIsDisplayed().performClick()
        assertEquals(listOf(RevecLevel.CLOSE), selected)
        rule.onNodeWithText("Appui court", substring = true).assertDoesNotExist()
    }

    @Test
    fun withoutChoiceTheHintShows() {
        setPanel(ContextLine.Hint)
        rule.onNodeWithText("Appui court", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Suivre au mieux :").assertDoesNotExist()
    }

    @Test
    fun aModeShowsItsTextAndCancel() {
        var cancelled = 0
        setPanel(ContextLine.Mode(RouteEditMode.Move(1)), onCancelMode = { cancelled++ })
        rule.onNodeWithText("Annuler").assertIsDisplayed().performClick()
        assertEquals(1, cancelled)
    }

    // --- Lot P2 : le tiroir à crans ---

    // Un profil dont la série n'a aucune altitude : le message du composant sert de témoin de présence.
    private val noElevationStats = stats.copy(elevationAvailable = false)
    private val twoPoints = listOf(TrackPoint(45.0, 6.0, null, null), TrackPoint(45.01, 6.0, null, null))
    private val profileMessage get() = appContext.getString(R.string.elevation_profile_unavailable)

    @Test
    fun theDrawerOpensOnTheSynthesisStopWithTheTodayContentAndTheStopRow() {
        setPanel(ContextLine.Hint, panelStats = noElevationStats, profilePoints = twoPoints)
        rule.onNodeWithText("Nouveau parcours").assertIsDisplayed()
        rule.onNodeWithText("6 points").assertIsDisplayed()
        rule.onNodeWithText("Appui court", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Synthèse").assertIsDisplayed()
        rule.onNodeWithText("Profil").assertIsDisplayed()
        rule.onNodeWithText("Détails").assertIsDisplayed()
        rule.onNodeWithText(profileMessage).assertIsNotDisplayed()
    }

    @Test
    fun theProfileStopShowsTheProfileBelowTheStopRowAndSynthesisHidesItAgain() {
        setPanel(ContextLine.Hint, panelStats = noElevationStats, profilePoints = twoPoints)
        rule.onNodeWithText("Profil").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(profileMessage).assertIsDisplayed()
        rule.onNodeWithText("6 points").assertIsDisplayed()
        rule.onNodeWithText("Synthèse").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(profileMessage).assertIsNotDisplayed()
    }

    @Test
    fun theDetailsStopIsActiveAndRevealsTheHelpLineBelowTheProfile() {
        setPanel(ContextLine.Hint, panelStats = noElevationStats, profilePoints = twoPoints)
        rule.onNodeWithText("Détails").assertIsEnabled()
        rule.onNodeWithText("Aide : choisir un itinéraire").assertIsNotDisplayed()
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Aide : choisir un itinéraire").assertIsDisplayed()
        rule.onNodeWithText(profileMessage).assertIsDisplayed()
    }

    @Test
    fun withoutProfilePointsTheProfileStopIsAnEmptyBlockAndTheContentStays() {
        setPanel(ContextLine.Hint, profilePoints = null)
        rule.onNodeWithText("Profil").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(profileMessage).assertDoesNotExist()
        rule.onNodeWithText("6 points").assertIsDisplayed()
        rule.onNodeWithText("Appui court", substring = true).assertIsDisplayed()
    }

    @Test
    fun theModesKeepTheirContentAtTheSynthesisStop() {
        setPanel(ContextLine.Choice(choice), profilePoints = twoPoints)
        rule.onNodeWithText("Suivre au mieux :").assertIsDisplayed()
        rule.onNodeWithText("Sentiers").assertIsDisplayed()
        rule.onNodeWithText("Synthèse").assertIsDisplayed()
    }

    @Test
    fun quitDialogHasThreeButtonsWhenSaveIsActive() {
        var saved = 0
        rule.setContent {
            MaterialTheme {
                QuitConfirmationDialog(quitDialogShape(RouteScreenKind.CREATE, true), onSave = { saved++ }, onCancel = {}, onDiscard = {})
            }
        }
        rule.onNodeWithText("Trace non enregistrée").assertIsDisplayed()
        rule.onNodeWithText("Enregistrer").assertIsDisplayed().performClick()
        rule.onNodeWithText("Annuler").assertIsDisplayed()
        rule.onNodeWithText("Ne pas enregistrer").assertIsDisplayed()
        assertEquals(1, saved)
    }

    @Test
    fun quitDialogHasTwoButtonsWhenSaveIsInactive() {
        rule.setContent {
            MaterialTheme {
                QuitConfirmationDialog(quitDialogShape(RouteScreenKind.EDIT, false), onSave = {}, onCancel = {}, onDiscard = {})
            }
        }
        rule.onNodeWithText("Enregistrer").assertDoesNotExist()
        rule.onNodeWithText("Annuler").assertIsDisplayed()
        rule.onNodeWithText("Ne pas enregistrer").assertIsDisplayed()
    }
}
