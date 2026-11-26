package com.bivouac.app.ui.route

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import com.bivouac.app.R
import com.bivouac.app.data.gpx.TrackStats
import com.bivouac.app.data.model.RouteVariant
import com.bivouac.app.route.RevecLevelChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** RIC-258 (lots R2 et R2b) : le panneau montre le mode en cours, l'aide des étiquettes, le signal de la Synthèse et la vue Détails. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr-w411dp-h1000dp")
class RouteCreationPanelVariantsTest {

    @get:Rule
    val rule = createComposeRule()

    private val stats = TrackStats(10000.0, 963.0, 960.0, 310)

    private fun setPanel(
        context: ContextLine,
        variant: RouteVariant? = RouteVariant.CLASSIC,
        warnings: List<DifficultWarning> = emptyList(),
        isLoop: Boolean = false,
        onOpenHelp: () -> Unit = {},
    ) = rule.setContent {
        MaterialTheme {
            RouteCreationPanel(
                title = R.string.route_create_title,
                stats = stats,
                missingElevationLegs = 0,
                pointCount = 2,
                isLoop = isLoop,
                save = SaveIconState(true, true),
                undoEnabled = true,
                context = context,
                onSave = {},
                onUndo = {},
                onQuit = {},
                onCancelMode = {},
                onSelectLevel = {},
                onTopMeasured = {},
                variant = variant,
                warnings = warnings,
                onOpenHelp = onOpenHelp,
            )
        }
    }

    @Test
    fun theSubtitleNamesTheCurrentVariantWithItsNameInBold() {
        setPanel(ContextLine.Hint, RouteVariant.AVOID_ROADS)
        val node = rule.onNodeWithText("2 points · itinéraire : Éviter les routes")
        node.assertIsDisplayed()
        val text = node.fetchSemanticsNode().config[SemanticsProperties.Text].single()
        val bold = text.spanStyles.single()
        assertEquals(FontWeight.Bold, bold.item.fontWeight)
        assertEquals("Éviter les routes", text.text.substring(bold.start, bold.end))
        assertEquals("rien d'autre n'est en gras, ni coloré", androidx.compose.ui.graphics.Color.Unspecified, bold.item.background)
    }

    @Test
    fun aLoopSubtitleAlsoNamesTheVariantAndWithoutVariantTheSubtitleIsTheOldOne() {
        setPanel(ContextLine.None, RouteVariant.SHORTEST, isLoop = true)
        rule.onNodeWithText("2 points · boucle · itinéraire : Plus court").assertIsDisplayed()
    }

    @Test
    fun withoutAVariantTheSubtitleIsTheOneOfBefore() {
        setPanel(ContextLine.Hint, variant = null)
        rule.onNodeWithText("2 points").assertIsDisplayed()
    }

    @Test
    fun theVariantsHintReplacesTheHintWhileLabelsAreShown() {
        setPanel(ContextLine.VariantsHint)
        rule.onNodeWithText("Toucher une étiquette", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Appui court", substring = true).assertDoesNotExist()
        setPanelAgainWithHint()
    }

    private fun setPanelAgainWithHint() {
        // Le panneau se recompose avec l'aide d'avant quand il n'y a plus d'étiquette (même contenu, autre ligne).
        assertEquals(ContextLine.Hint, contextLine(RouteEditMode.None, null, false, labelsShown = false))
        assertEquals(ContextLine.VariantsHint, contextLine(RouteEditMode.None, null, false, labelsShown = true))
    }

    @Test
    fun theModesAndTheChoiceKeepTheirLineWhateverTheLabels() {
        val move = RouteEditMode.Move(1)
        assertEquals(ContextLine.Mode(move), contextLine(move, null, false, labelsShown = true))
        assertEquals(ContextLine.Mode(RouteEditMode.Insert(0)), contextLine(RouteEditMode.Insert(0), null, false, labelsShown = true))
        val choice = RevecLevelChoice(listOf(com.bivouac.app.route.revec.RevecLevel.CLOSE), com.bivouac.app.route.revec.RevecLevel.CLOSE)
        assertEquals(ContextLine.Choice(choice), contextLine(RouteEditMode.None, choice, false, labelsShown = true))
    }

    @Test
    fun theVariantsHintAlsoShowsOnAClosedLoopWhileLabelsAreShown() {
        assertEquals(ContextLine.VariantsHint, contextLine(RouteEditMode.None, null, true, labelsShown = true))
        assertEquals("sans étiquette, boucle fermée : rien", ContextLine.None, contextLine(RouteEditMode.None, null, true, labelsShown = false))
        setPanel(ContextLine.VariantsHint, isLoop = true)
        rule.onNodeWithText("Toucher une étiquette", substring = true).assertIsDisplayed()
    }

    // --- Synthèse : la ligne de signal ---

    private fun signal(n: Int) = listOf(DifficultWarning(2, 55, 5, n))

    @Test
    fun theSynthesisHasOneSignalLineInTheSingularForOnePassage() {
        setPanel(ContextLine.Hint, warnings = signal(1))
        rule.onNodeWithText("1 passage difficile").assertIsDisplayed()
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Passage difficile"))[0].assertIsDisplayed()
    }

    @Test
    fun theSignalLineCountsThePassagesOfAllTheRetainedTracksInThePlural() {
        setPanel(ContextLine.Hint, warnings = listOf(DifficultWarning(2, 55, 5, 1), DifficultWarning(3, 116, 4, 2)))
        rule.onNodeWithText("3 passages difficiles").assertIsDisplayed()
        assertEquals("une seule ligne de signal", 1, rule.onAllNodesWithTextCount("passage"))
    }

    @Test
    fun theSynthesisNoLongerHoldsTheWarningLinesAndWithoutPassagesThereIsNoSignal() {
        setPanel(ContextLine.Hint, warnings = signal(1))
        rule.onNodeWithText("Tronçon 2 : 55 m de sentier très difficile (T5)").assertIsNotDisplayed()
    }

    @Test
    fun withoutPassagesThereIsNoSignalLine() {
        assertEquals(0, difficultPassageCount(emptyList()))
        setPanel(ContextLine.Hint)
        assertEquals(0, rule.onAllNodesWithTextCount("passage"))
    }

    @Test
    fun touchingTheSignalLineOpensTheDetailsStop() {
        setPanel(ContextLine.Hint, warnings = listOf(DifficultWarning(2, 55, 5, 1)))
        rule.onNodeWithText("Tronçon 2 : 55 m de sentier très difficile (T5)").assertIsNotDisplayed()
        rule.onNodeWithText("1 passage difficile").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Tronçon 2 : 55 m de sentier très difficile (T5)").assertIsDisplayed()
        rule.onNodeWithText("Passages difficiles").assertIsDisplayed()
    }

    // --- Détails ---

    @Test
    fun theDetailsStopIsAlwaysActiveEvenWithoutPassages() {
        setPanel(ContextLine.Hint)
        rule.onNodeWithText("Détails").assertIsEnabled()
        rule.onNodeWithText("Aide : choisir un itinéraire").assertIsNotDisplayed()
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Aide : choisir un itinéraire").assertIsDisplayed()
        assertEquals("pas de titre sans passage", 0, rule.onAllNodesWithTextCount("Passages difficiles"))
    }

    @Test
    fun theDetailsHoldTheTitleOneLinePerLegWithoutCapAndTheHelpLineLast() {
        val many = (1..8).map { DifficultWarning(it, 100 * it, 4, 1) }
        setPanel(ContextLine.Hint, warnings = many)
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Passages difficiles").assertIsDisplayed()
        assertEquals("les huit lignes, sans plafond", 8, rule.onAllNodesWithTextCount("Tronçon "))
        val lastLine = rule.onNodeWithText("Tronçon 8 : 800 m de sentier difficile (T4)").fetchSemanticsNode().boundsInRoot.top
        val help = rule.onNodeWithText("Aide : choisir un itinéraire").fetchSemanticsNode().boundsInRoot.top
        assertTrue("l'aide vient après la dernière ligne", help > lastLine)
    }

    @Test
    fun theHelpLineOpensTheHelp() {
        var opened = 0
        setPanel(ContextLine.Hint, onOpenHelp = { opened++ })
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Aide : choisir un itinéraire").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun oneWarningLineShowsTheLegTheLengthAndTheGradeInTheDetails() {
        setPanel(ContextLine.Hint, warnings = listOf(DifficultWarning(1, 350, 4)))
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Tronçon 1 : 350 m de sentier difficile (T4)").assertIsDisplayed()
    }

    @Test
    fun aVeryDifficultGradeAndTwoLegsGiveTwoLinesInTheDetails() {
        setPanel(ContextLine.Hint, warnings = listOf(DifficultWarning(1, 350, 4), DifficultWarning(3, 1240, 5)))
        rule.onNodeWithText("Détails").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Tronçon 1 : 350 m de sentier difficile (T4)").assertIsDisplayed()
        rule.onNodeWithText("Tronçon 3 : 1", substring = true).assertIsDisplayed()
        val text = rule.onNodeWithText("Tronçon 3 : 1", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertTrue(text.endsWith(" m de sentier très difficile (T5)"))
    }

    @Test
    fun noWarningNoLine() {
        setPanel(ContextLine.Hint)
        assertFalse(rule.onAllNodesWithTextCount("sentier difficile") > 0)
        assertEquals(0, rule.onAllNodesWithTextCount("passage difficile"))
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().size
}
